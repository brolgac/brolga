/*
 * Where clang puts a struct argument that does not travel in registers, for the cases of issue 614
 * that Apple's "Writing ARM64 code for Apple platforms" does not settle. brolgac sorts arguments
 * by the rule in crates/brolga-rt/src/c_abi.rs; this shows what the platform's compiler does.
 *
 *     cc -o apple-places AppleArgumentPlaces.c && ./apple-places
 *
 * It needs an AArch64 machine: a Mac with Apple silicon, or AArch64 Linux, where the expectations
 * are those of AAPCS64 instead. It prints one line for each argument, "where clang put it" beside
 * "where brolgac puts it", and exits with 1 when a line differs. A difference means the rule in
 * c_abi.rs, and its unit test, are wrong for that platform.
 *
 * A function written in assembly, "spy", records the argument registers and the stack as it was
 * entered. Each call goes through a pointer of the type in question, so the compiler places the
 * arguments as it would for any function of that type.
 */
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#if !defined(__aarch64__)
#error "This probe needs an AArch64 machine."
#endif

struct record {
    uint64_t x[8];
    uint64_t d[8];
    uint8_t stack[96];
};

struct record spied;
extern void spy(void);

#if defined(__APPLE__)
#define SYMBOL(name) "_" #name
#define PAGE_OF(name) "_" #name "@PAGE"
#define WITHIN_PAGE(name) "_" #name "@PAGEOFF"
#else
#define SYMBOL(name) #name
#define PAGE_OF(name) #name
#define WITHIN_PAGE(name) ":lo12:" #name
#endif

#define COPY(from, to) "  ldp x11, x12, [sp, #" #from "]\n  stp x11, x12, [x9, #" #to "]\n"

__asm__(".text\n"
        ".globl " SYMBOL(spy) "\n"
        ".p2align 2\n"
        SYMBOL(spy) ":\n"
        "  adrp x9, " PAGE_OF(spied) "\n"
        "  add x9, x9, " WITHIN_PAGE(spied) "\n"
        "  stp x0, x1, [x9, #0]\n"
        "  stp x2, x3, [x9, #16]\n"
        "  stp x4, x5, [x9, #32]\n"
        "  stp x6, x7, [x9, #48]\n"
        "  stp d0, d1, [x9, #64]\n"
        "  stp d2, d3, [x9, #80]\n"
        "  stp d4, d5, [x9, #96]\n"
        "  stp d6, d7, [x9, #112]\n"
        COPY(0, 128) COPY(16, 144) COPY(32, 160) COPY(48, 176) COPY(64, 192) COPY(80, 208)
        "  ret\n");

struct bytes3 {
    char a, b, c;
};
struct ints3 {
    int a, b, c;
};
struct floats3 {
    float a, b, c;
};
struct doubles4 {
    double a, b, c, d;
};
struct gapped {
    float a;
    int none[0];
    float b;
};

static int differences;

/* The calls go through this, so the compiler knows nothing of what is called. */
static void (*volatile entry)(void) = spy;

/* The offset of the first `size` bytes on the stack that equal `value`, or -1. */
static int found_at(const void *value, size_t size) {
    for (size_t at = 0; at + size <= sizeof spied.stack; at++) {
        if (memcmp(spied.stack + at, value, size) == 0) {
            return (int)at;
        }
    }
    return -1;
}

static void place(const char *what, const void *value, size_t size, int ours) {
    int clang = found_at(value, size);
    printf("%-52s clang: stack + %3d   brolgac: stack + %3d%s\n", what, clang, ours,
           clang == ours ? "" : "   DIFFERS");
    differences += clang != ours;
}

#if defined(__APPLE__)
#define APPLE_OR(apple, other) (apple)
#else
#define APPLE_OR(apple, other) (other)
#endif

/* Eight integers and eight doubles fill every argument register. */
#define FILLED_TYPES                                                                              \
    long, long, long, long, long, long, long, long, double, double, double, double, double,       \
        double, double, double
#define FILLED 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0

int main(void) {
    struct bytes3 b3 = {0x11, 0x12, 0x13};
    struct ints3 i3 = {0x31323334, 0x35363738, 0x393a3b3c};
    char after_b3 = 0x21, after_i3 = 0x22;

    /* Case 1: a composite that is not an HFA, as a named argument on the stack. */
    ((void (*)(FILLED_TYPES, struct bytes3, char, struct ints3, char))entry)(FILLED, b3, after_b3,
                                                                           i3, after_i3);
    place("struct {char[3]}", &b3, 3, 0);
    place("the char after it", &after_b3, 1, 8);
    place("struct {int, int, int}", &i3, 12, 16);
    place("the char after it", &after_i3, 1, 32);

    /* Case 2: an HFA as a named argument on the stack. */
    struct floats3 first = {1.5f, 2.5f, 3.5f}, second = {4.5f, 5.5f, 6.5f};
    char between = 0x41;
    float last = 7.5f;
    ((void (*)(FILLED_TYPES, struct floats3, char, struct floats3, float))entry)(
        FILLED, first, between, second, last);
    place("struct {float, float, float}", &first, 12, 0);
    place("the char after it", &between, 1, APPLE_OR(12, 16));
    place("a second struct of three floats", &second, 12, APPLE_OR(16, 24));
    place("the float after it", &last, 4, APPLE_OR(28, 40));

    /* The variable arguments, which the documents do settle. */
    struct doubles4 d4 = {1.25, 2.25, 3.25, 4.25};
    int word = 0x51525354;
    ((void (*)(FILLED_TYPES, ...))entry)(FILLED, d4, b3, word);
    place("variable: struct of four doubles, copied whole", &d4, 32, 0);
    place("variable: struct {char[3]}", &b3, 3, 32);
    place("variable: int", &word, 4, 40);

    /* Case 3: does an array of no elements stop two floats from being an HFA? brolgac says yes. */
    struct gapped g = {8.5f, {}, 9.5f};
    memset(&spied, 0, sizeof spied);
    ((void (*)(struct gapped))entry)(g);
    int in_vector_registers = memcmp(&spied.d[0], &g.a, 4) == 0 && memcmp(&spied.d[1], &g.b, 4) == 0;
    printf("%-52s clang: %-19s brolgac: %s%s\n", "struct {float, int[0], float}",
           in_vector_registers ? "s0 and s1" : "not in s0 and s1", "not in s0 and s1",
           in_vector_registers ? "   DIFFERS" : "");
    differences += in_vector_registers;

    printf("%d difference(s)\n", differences);
    return differences != 0;
}
