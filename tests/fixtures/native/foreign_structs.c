/* The C side of the ForeignStructs fixture. */
#include <errno.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>

struct pair { int32_t a, b; };
struct three { int8_t c[3]; };
struct seven { int8_t c[7]; };
struct mixed { float x; int32_t n; double y; };
struct point3 { float x, y, z; };
struct big { int64_t a, b, c; };
struct empty {};
union number { int32_t i; float f; };
struct tagged { int8_t tag; union number value; };

static long long calls;
long long calls_made(void) { return calls; }

struct pair make_pair(int32_t a, int32_t b) { calls++; struct pair p = {a, b}; return p; }
struct pair swap(struct pair p) { calls++; struct pair q = {p.b, p.a}; return q; }
int64_t both(struct pair p, struct pair q) { calls++; return p.a + 10 * p.b + 100 * q.a + 1000 * q.b; }
struct three make_three(void) { calls++; struct three t = {{1, 2, 3}}; return t; }
struct seven make_seven(void) { calls++; struct seven s = {{1, 2, 3, 4, 5, 6, 7}}; return s; }
int32_t sum_seven(struct seven s) {
    calls++;
    int32_t sum = 0;
    for (int i = 0; i < 7; i++) sum = 10 * sum + s.c[i];
    return sum;
}
struct mixed scale(struct mixed m, double by) {
    calls++;
    struct mixed r = {(float) (m.x * by), (int32_t) (m.n * by), m.y * by};
    return r;
}
struct point3 add(struct point3 a, struct point3 b) {
    calls++;
    struct point3 r = {a.x + b.x, a.y + b.y, a.z + b.z};
    return r;
}
struct big make_big(int64_t a) { calls++; struct big b = {a, a + 1, a + 2}; return b; }
struct big next_big(struct big b) { calls++; b.a++; b.b++; b.c++; return b; }
int32_t take_tagged(struct tagged t) { calls++; return t.tag == 0 ? t.value.i : (int32_t) t.value.f; }
union number as_number(float f) { calls++; union number n; n.f = f; return n; }
struct empty make_empty(void) { calls++; struct empty e; return e; }

/* The whole register an argument came in. */
int64_t whole(int64_t value) { calls++; return value; }

int32_t fail(int32_t with) { calls++; errno = with; return -1; }
struct pair fail_pair(int32_t with) { calls++; errno = with; struct pair p = {with, -with}; return p; }
struct big fail_big(int32_t with) { calls++; errno = with; struct big b = {with, 0, -with}; return b; }
double fail_double(double with) { calls++; errno = (int) with; return with / 2; }

/* One letter of `kinds` for each variable argument. */
int64_t variable(const char *kinds, ...) {
    calls++;
    va_list ap;
    va_start(ap, kinds);
    int64_t h = 0;
    for (const char *k = kinds; *k; k++) {
        switch (*k) {
        case 'i': h = 31 * h + va_arg(ap, int32_t); break;
        case 'j': h = 31 * h + va_arg(ap, int64_t); break;
        case 'd': h = 31 * h + (int64_t) (8 * va_arg(ap, double)); break;
        case 'p': { struct pair p = va_arg(ap, struct pair); h = 31 * h + p.a + 7 * p.b; break; }
        case 'b': { struct big b = va_arg(ap, struct big); h = 31 * h + b.a + 7 * b.c; break; }
        case 'P': { struct point3 p = va_arg(ap, struct point3); h = 31 * h + (int64_t) (p.x + 3 * p.y + 9 * p.z); break; }
        }
    }
    va_end(ap);
    return h;
}

struct callback_pair { int32_t a, b; };
struct callback_pair struct_callback(struct callback_pair value, int32_t (*callback)(int32_t, int32_t)) {
    value.a = callback(value.a, value.b);
    return value;
}

struct pair echo_pair(struct pair value) { return value; }
struct point3 echo_point(struct point3 value) { return value; }
struct big echo_big(struct big value) { return value; }

struct big struct_callback_big(struct big value, int32_t (*callback)(int32_t, int32_t)) {
    value.a = callback((int32_t) value.a, (int32_t) value.b);
    errno = 41;
    return value;
}
