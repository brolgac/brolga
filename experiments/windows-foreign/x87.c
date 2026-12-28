#ifdef _WIN32
#define EXPORT __declspec(dllexport)
#else
#define EXPORT
#endif
typedef long long (*step)(long long);

static unsigned short word(void) {
    unsigned short w;
    __asm__ volatile("fnstcw %0" : "=m"(w));
    return w;
}
static void set(unsigned short w) {
    __asm__ volatile("fldcw %0" : : "m"(w));
}

EXPORT long long x87_word(void) { return word(); }

/* Calls back with the x87 control word `inside`, and says what the word is afterwards. */
EXPORT long long with_word(step callback, long long inside) {
    unsigned short before = word();
    set((unsigned short)inside);
    long long got = callback(inside);
    unsigned short after = word();
    set(before);
    return (long long)after << 32 | (got & 0xffffffff);
}

/* Leaves the word changed when it returns. */
EXPORT void leave_word(long long w) { set((unsigned short)w); }

/* A long double sum, which the x87 unit does: its precision setting decides the result. */
EXPORT double wide_sum(void) {
    volatile long double a = 1.0L, b = 1e-18L;
    volatile long double c = a + b;
    return (double)((c - a) * 1e18L);
}
