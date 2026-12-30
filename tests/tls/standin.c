/* A stand-in for libssl and libcrypto, to test our binding. It implements no TLS: records are
 * [type, length, bytes] and every answer is chosen here, from those README.md lists. It aborts on
 * a call the documentation forbids and on a handle that is freed twice, used late or never freed. */
#include <pthread.h>
#include <sched.h>
#include <signal.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

/* The functions a fault plan can name. The driver uses the same order. */
enum fn {
    F_CTX_NEW, F_CTX_PATHS, F_CTX_MIN, F_CTX_MAX,
    F_NEW, F_CLEAR_FLAGS, F_SET_HOST, F_SET_IP, F_SNI, F_BIO_PAIR,
    F_BIO_WRITE, F_BIO_READ, F_BIO_SHUTDOWN,
    F_CONNECT, F_READ, F_WRITE, F_SHUTDOWN,
    F_PEER_CERT, F_VERIFY, F_CHECK_NAME, F_STANDARD_NAME, F_VERSION, F_SESSION_ID, F_PENDING, F_COUNT
};
/* Ways of failing. An I/O call takes the first six, and W_ALERT only when planned; the others have
 * the one way, W_FAIL. */
enum way { W_NONE, W_SSL, W_SYSCALL, W_ZERO, W_WANT_READ, W_WANT_WRITE, W_SSL_ZERO,
           W_SYSCALL_ZERO, W_ALERT, W_FAIL = 1 };

#define ERR_WANT_READ 2
#define ERR_WANT_WRITE 3
#define ERR_SYSCALL 5
#define ERR_ZERO_RETURN 6
#define ERR_SSL 1

#define SEQUENCE_CALLS 200000
#define SEQUENCE_SECONDS 20

static long long seed_now;
static uint64_t rng_state;
static int random_permille;
static unsigned long decisions, calls_in_sequence;
static unsigned long muted[4096];
static int muted_count;
static unsigned long counts[F_COUNT];
static int plan_fn = -1, plan_way;
static unsigned long plan_ordinal;
static int plan_hit;
static unsigned long fatal_answers, failed_answers, zero_returns, io_calls, handshakes;
static unsigned long shutdown_wants_input, send_failures;
static long unsent; /* produced bytes in a BIO that the transport side has not taken */
static _Atomic unsigned long long total_calls;
static _Atomic long started_at;
static int tracing;

static void say(const char *format, ...) {
    char text[512];
    va_list args;
    va_start(args, format);
    int n = vsnprintf(text, sizeof(text), format, args);
    va_end(args);
    if (n > 0 && write(2, text, (size_t)n < sizeof(text) ? (size_t)n : sizeof(text) - 1) < 0)
        _exit(98);
}
#define BROKEN(...) do { say("stand-in: seed %lld: ", seed_now); say(__VA_ARGS__); say("\n"); \
    abort(); } while (0)
#define REQUIRE(condition, ...) do { if (!(condition)) BROKEN(__VA_ARGS__); } while (0)

/* ---- handles ---- */
enum kind { K_CTX = 1, K_SSL, K_BIO };
typedef struct Handle { uint32_t magic; int kind, dead; atomic_int busy; } Handle;
#define MAGIC 0x57a4d1e5u
#define QUARANTINE 2048
static Handle *quarantine[QUARANTINE];
static int quarantine_next;
static long live[4];
/* Of live[K_CTX], those of each side. */
static long side_contexts[2];

typedef struct Bytes { unsigned char *data; size_t size, room; } Bytes;

typedef struct Bio {
    Handle h;
    struct Bio *peer;
    size_t capacity; /* of what was written to this half and not yet read from the other */
    Bytes written;
    int write_ended, owned_by_ssl;
    /* The client was told no certificate or a bad one after a handshake that succeeded. */
    int peer_refused;
} Bio;

typedef struct Context { Handle h; long min, max, mode; uint64_t options; int verify, level, roots, server; } Context;

typedef struct Connection {
    Handle h;
    Context *ctx;
    Bio *bio;
    char host[256];
    unsigned char address[16];
    size_t address_length;
    int name_asked;
    int ip, sni, flags_set, cleared_time, certs_cleared;
    int error, awaiting_ret;
    int fatal, connected, sent_flight, got_flight, got_close, sent_close;
    /* A write was answered with ZERO_RETURN, which the client must report, not try again. */
    int write_refused;
    long verification;
    int verify_asked, certificate_asked;
    Bytes unprocessed; /* taken from the BIO, not yet a whole record or not yet looked at */
    Bytes plain;       /* the rest of the current data record */
    Bytes out_rest;    /* produced, not yet accepted by the BIO */
    unsigned long long input_total, wanted_at;
    int want_input;    /* a write that needs input first */
    const void *write_pointer;
    unsigned char *frozen;
    size_t write_length;
    int write_pending, write_wants_write, write_emitted;
    char session_marker, id[32];
    unsigned id_length;
    int version;
} Connection;

static _Thread_local Connection *awaiting;
/* The connection made last, which is the only one of a sequence with several threads. */
static Connection *newest;
#define QUEUE_ROOM 16
#define MANY_ERRORS 12
static _Thread_local unsigned long queue[QUEUE_ROOM];
/* The entries a failure leaves: chosen at random where this is negative. */
static int depth = -1;
static _Thread_local int queued, cleared;

static void append(Bytes *b, const void *data, size_t n) {
    if (b->size + n > b->room) {
        b->room = (b->size + n) * 2 + 64;
        b->data = realloc(b->data, b->room);
        REQUIRE(b->data, "out of memory in the stand-in");
    }
    if (n) memcpy(b->data + b->size, data, n);
    b->size += n;
}
static void drop_front(Bytes *b, size_t n) {
    memmove(b->data, b->data + n, b->size - n);
    b->size -= n;
}

static uint64_t next_random(void) {
    uint64_t z = (rng_state += 0x9e3779b97f4a7c15ULL);
    z = (z ^ (z >> 30)) * 0xbf58476d1ce4e5b9ULL;
    z = (z ^ (z >> 27)) * 0x94d049bb133111ebULL;
    return z ^ (z >> 31);
}
/* One decision with a default: zero unless this sequence is random, chooses it and it is not
 * muted. Otherwise a number from 1 to ways. Muting one never moves the draws of the others. */
static int decide(int permille, int ways) {
    if (!random_permille) return 0;
    unsigned long index = decisions++;
    uint64_t r = next_random();
    if ((int)(r % 1000) >= permille * random_permille / 100) return 0;
    for (int i = 0; i < muted_count; i++)
        if (muted[i] == index) return 0;
    int chosen = 1 + (int)((r >> 20) % (unsigned)ways);
    if (tracing) say("  decision %lu: %d of %d\n", index, chosen, ways);
    return chosen;
}
/* The planned fault for this call of `f`, or W_NONE. Counts the call. */
static int planned(enum fn f) {
    unsigned long ordinal = ++counts[f];
    if (plan_fn == (int)f && plan_ordinal == ordinal) {
        plan_hit = 1;
        return plan_way;
    }
    return W_NONE;
}

/* A call whose failure has to reach the program: a planned one, or a rare random one. */
static int refuses(enum fn f) {
    if (!planned(f) && !decide(3, 1)) return 0;
    fatal_answers++;
    return 1;
}

static void entered(const char *name) {
    atomic_fetch_add_explicit(&total_calls, 1, memory_order_relaxed);
    REQUIRE(awaiting == NULL, "%s between a failed call and its SSL_get_error", name);
    REQUIRE(++calls_in_sequence < SEQUENCE_CALLS, "%s: over %d calls in one sequence, a loop", name,
            SEQUENCE_CALLS);
}

static void check(const void *pointer, int kind, const char *name) {
    const Handle *h = pointer;
    REQUIRE(h, "%s of a null handle", name);
    REQUIRE(h->magic == MAGIC && h->kind == kind, "%s of something that is no handle of its kind", name);
    REQUIRE(!h->dead, "%s after the handle was freed", name);
}
static void enter_on(const void *pointer, int kind, const char *name) {
    check(pointer, kind, name);
    entered(name);
    Handle *h = (Handle *)pointer;
    REQUIRE(!atomic_exchange(&h->busy, 1), "%s while another thread is in a call on the handle", name);
    if (random_permille && (decisions & 63) == 0) sched_yield();
    atomic_store(&h->busy, 0);
}

static void *make(size_t size, int kind) {
    Handle *h = calloc(1, size);
    REQUIRE(h, "out of memory in the stand-in");
    h->magic = MAGIC;
    h->kind = kind;
    live[kind]++;
    return h;
}
static void release(Handle *h) {
    h->dead = 1;
    live[h->kind]--;
    Handle *old = quarantine[quarantine_next];
    if (old) {
        old->magic = 0;
        free(old);
    }
    quarantine[quarantine_next] = h;
    quarantine_next = (quarantine_next + 1) % QUARANTINE;
}

/* ---- error queue ---- */
static void push_errors(int n) {
    for (int i = 0; i < n && queued < QUEUE_ROOM; i++) queue[queued++] = 4000 + i;
}
/* What a failure leaves in the queue: none, one, two, three or many entries. */
static void leave_errors(void) {
    static const int depths[] = {0, 1, 2, 3, MANY_ERRORS};
    push_errors(depth >= 0 ? depth : depths[next_random() % 5]);
}
void ERR_clear_error(void) {
    entered("ERR_clear_error");
    queued = 0;
    cleared = 1;
}
unsigned long ERR_get_error(void) {
    entered("ERR_get_error");
    if (!queued) return 0;
    unsigned long first = queue[0];
    memmove(queue, queue + 1, sizeof(queue[0]) * (size_t)--queued);
    return first;
}
unsigned long ERR_peek_error(void) {
    entered("ERR_peek_error");
    return queued ? queue[0] : 0;
}
unsigned long ERR_peek_last_error(void) {
    entered("ERR_peek_last_error");
    return queued ? queue[queued - 1] : 0;
}
void ERR_error_string_n(unsigned long code, char *buffer, size_t length) {
    entered("ERR_error_string_n");
    REQUIRE(length > 0, "ERR_error_string_n without room");
    snprintf(buffer, length, "stand-in reason %lu", code);
}

/* ---- version and context ---- */
unsigned int OPENSSL_version_major(void) {
    entered("OPENSSL_version_major");
    const char *major = getenv("TLS_FAKE_MAJOR");
    return major ? (unsigned)atoi(major) : 4;
}
const char *OpenSSL_version(int type) {
    entered("OpenSSL_version");
    (void)type;
    return "OpenSSL 4 stand-in";
}
const void *TLS_client_method(void) {
    entered("TLS_client_method");
    return (const void *)&live;
}
const void *TLS_server_method(void) {
    entered("TLS_server_method");
    return (const void *)&side_contexts;
}
void *SSL_CTX_new(const void *method) {
    entered("SSL_CTX_new");
    REQUIRE(method == (const void *)&live || method == (const void *)&side_contexts,
            "SSL_CTX_new of another method");
    REQUIRE(cleared, "SSL_CTX_new with a stale error queue");
    cleared = 0;
    if (planned(F_CTX_NEW)) {
        leave_errors();
        return NULL;
    }
    Context *c = make(sizeof(*c), K_CTX);
    c->server = method == (const void *)&side_contexts;
    side_contexts[c->server]++;
    c->min = 0x304;
    c->max = 0x304;
    c->level = 3;
    c->options = (1UL << 7) | (1UL << 2) | (1UL << 18) | (1UL << 3);
    return c;
}
void SSL_CTX_free(Context *c) {
    enter_on(c, K_CTX, "SSL_CTX_free");
    side_contexts[c->server]--;
    release(&c->h);
}
int SSL_CTX_set_default_verify_paths(Context *c) {
    enter_on(c, K_CTX, "SSL_CTX_set_default_verify_paths");
    if (planned(F_CTX_PATHS)) {
        leave_errors();
        return 0;
    }
    c->roots++;
    return 1;
}
void SSL_CTX_set_verify(Context *c, int mode, void *callback) {
    enter_on(c, K_CTX, "SSL_CTX_set_verify");
    REQUIRE(!callback, "a verify callback");
    c->verify = mode;
}
long SSL_CTX_ctrl(Context *c, int op, long value, void *p) {
    enter_on(c, K_CTX, "SSL_CTX_ctrl");
    REQUIRE(!p, "SSL_CTX_ctrl with a pointer");
    switch (op) {
    case 33: return c->mode |= value;
    case 130: return c->min;
    case 131: return c->max;
    case 123:
        if (planned(F_CTX_MIN)) return 0;
        c->min = value;
        return 1;
    case 124:
        if (planned(F_CTX_MAX)) return 0;
        c->max = value;
        return 1;
    default: BROKEN("SSL_CTX_ctrl operation %d", op);
    }
}
uint64_t SSL_CTX_set_options(Context *c, uint64_t flags) {
    enter_on(c, K_CTX, "SSL_CTX_set_options");
    return c->options |= flags;
}
uint64_t SSL_CTX_clear_options(Context *c, uint64_t flags) {
    enter_on(c, K_CTX, "SSL_CTX_clear_options");
    return c->options &= ~flags;
}
int SSL_CTX_get_security_level(Context *c) {
    enter_on(c, K_CTX, "SSL_CTX_get_security_level");
    return c->level;
}
void SSL_CTX_set_security_level(Context *c, int level) {
    enter_on(c, K_CTX, "SSL_CTX_set_security_level");
    c->level = level;
}

/* ---- connection setup ---- */
void *SSL_new(Context *c) {
    enter_on(c, K_CTX, "SSL_new");
    REQUIRE(cleared, "SSL_new with a stale error queue");
    cleared = 0;
    REQUIRE(c->roots == 1 && c->verify == 1 && c->level >= 2 && (c->mode & 4), "SSL_new of a context that does not check the peer");
    REQUIRE(c->min >= 0x303 && c->max && c->max <= 0x304, "SSL_new of a context with old protocols");
    REQUIRE((c->options & ((1UL << 30) | (1UL << 17))) == ((1UL << 30) | (1UL << 17))
                    && !(c->options & ((1UL << 7) | (1UL << 2) | (1UL << 18) | (1UL << 3))),
            "SSL_new of a context with unwanted options");
    if (refuses(F_NEW)) {
        leave_errors();
        return NULL;
    }
    Connection *s = make(sizeof(*s), K_SSL);
    s->ctx = c;
    newest = s;
    return s;
}
static void free_bio(Bio *b) {
    if (b->owned_by_ssl) unsent -= (long)b->written.size;
    free(b->written.data);
    b->written = (Bytes){0};
    release(&b->h);
}
void SSL_free(Connection *s) {
    enter_on(s, K_SSL, "SSL_free");
    if (s->bio) free_bio(s->bio);
    free(s->unprocessed.data);
    free(s->plain.data);
    free(s->out_rest.data);
    free(s->frozen);
    release(&s->h);
}
void SSL_set_bio(Connection *s, Bio *read_half, Bio *write_half) {
    enter_on(s, K_SSL, "SSL_set_bio");
    check(read_half, K_BIO, "SSL_set_bio");
    REQUIRE(read_half == write_half && !s->bio && !read_half->owned_by_ssl, "SSL_set_bio of other halves");
    read_half->owned_by_ssl = 1;
    s->bio = read_half;
}
void *SSL_get0_param(Connection *s) {
    enter_on(s, K_SSL, "SSL_get0_param");
    return s;
}
int X509_VERIFY_PARAM_clear_flags(Connection *s, unsigned long flags) {
    enter_on(s, K_SSL, "X509_VERIFY_PARAM_clear_flags");
    REQUIRE(flags == 0x200002, "other verify flags cleared");
    if (refuses(F_CLEAR_FLAGS)) return 0;
    s->cleared_time = 1;
    return 1;
}
void X509_VERIFY_PARAM_set_hostflags(Connection *s, unsigned int flags) {
    enter_on(s, K_SSL, "X509_VERIFY_PARAM_set_hostflags");
    /* NO_PARTIAL_WILDCARDS and NEVER_CHECK_SUBJECT, x509v3.h. */
    s->flags_set = flags == (0x4 | 0x20);
}
int X509_VERIFY_PARAM_set1_host(Connection *s, const char *host, size_t length) {
    enter_on(s, K_SSL, "X509_VERIFY_PARAM_set1_host");
    if (refuses(F_SET_HOST)) return 0;
    REQUIRE(length > 0 && length < sizeof(s->host) && strlen(host) == length, "set1_host of another length");
    memcpy(s->host, host, length + 1);
    return 1;
}
int X509_VERIFY_PARAM_set1_ip(Connection *s, const unsigned char *ip, size_t length) {
    enter_on(s, K_SSL, "X509_VERIFY_PARAM_set1_ip");
    REQUIRE(ip && (length == 4 || length == 16), "set1_ip of another length");
    if (refuses(F_SET_IP)) return 0;
    memcpy(s->address, ip, length);
    s->address_length = length;
    s->ip = 1;
    return 1;
}
long SSL_ctrl(Connection *s, int op, long type, void *name) {
    enter_on(s, K_SSL, "SSL_ctrl");
    REQUIRE(op == 55 && type == 0 && name && !strcmp(name, s->host), "another SSL_ctrl");
    if (refuses(F_SNI)) return 0;
    s->sni = 1;
    return 1;
}
int BIO_new_bio_pair(Bio **a, size_t na, Bio **b, size_t nb) {
    entered("BIO_new_bio_pair");
    REQUIRE(a && b && na == 16645 && nb == 16384, "BIO_new_bio_pair of other sizes");
    if (refuses(F_BIO_PAIR)) {
        *a = *b = NULL;
        leave_errors();
        return 0;
    }
    *a = make(sizeof(Bio), K_BIO);
    *b = make(sizeof(Bio), K_BIO);
    (*a)->capacity = na;
    (*b)->capacity = nb;
    (*a)->peer = *b;
    (*b)->peer = *a;
    return 1;
}
int BIO_free(Bio *b) {
    enter_on(b, K_BIO, "BIO_free");
    REQUIRE(!b->owned_by_ssl, "BIO_free of the half SSL_free frees");
    free_bio(b);
    return 1;
}

/* ---- the transport side of the pair ---- */
int BIO_write_ex(Bio *b, const void *input, size_t length, size_t *written) {
    enter_on(b, K_BIO, "BIO_write_ex");
    REQUIRE(!b->write_ended, "BIO_write_ex after the end of input");
    REQUIRE(length > 0 && input && written, "BIO_write_ex of nothing");
    size_t space = b->capacity - b->written.size;
    if (planned(F_BIO_WRITE) || decide(5, 1) || space == 0) return 0;
    size_t n = length < space ? length : space;
    /* A short count is only documented while the buffer holds something. */
    if (b->written.size && n > 1 && decide(200, 1)) n = 1 + next_random() % (n - 1);
    append(&b->written, input, n);
    *written = n;
    return 1;
}
int BIO_read_ex(Bio *b, void *output, size_t length, size_t *read_out) {
    enter_on(b, K_BIO, "BIO_read_ex");
    Bytes *from = &b->peer->written;
    /* What is queued then is the client's Finished, and no alert. */
    REQUIRE(!b->peer->peer_refused, "queued output taken for a peer the client refused");
    if (from->size == 0 || length == 0) return 0;
    if (refuses(F_BIO_READ)) {
        send_failures++;
        return 0;
    }
    size_t n = length < from->size ? length : from->size;
    if (n > 1 && decide(100, 1)) n = 1 + next_random() % (n - 1);
    memcpy(output, from->data, n);
    drop_front(from, n);
    unsent -= (long)n;
    *read_out = n;
    return 1;
}
size_t BIO_ctrl_pending(Bio *b) {
    enter_on(b, K_BIO, "BIO_ctrl_pending");
    return b->peer->written.size;
}
long BIO_ctrl(Bio *b, int op, long value, void *p) {
    enter_on(b, K_BIO, "BIO_ctrl");
    REQUIRE(op == 142 && !value && !p, "another BIO_ctrl");
    if (refuses(F_BIO_SHUTDOWN)) return 0;
    b->write_ended = 1;
    return 1;
}

/* ---- records ---- */
static void emit(Connection *s, unsigned char type, const void *data, size_t n) {
    unsigned char head[3] = {type, (unsigned char)(n >> 8), (unsigned char)n};
    append(&s->out_rest, head, 3);
    append(&s->out_rest, data, n);
}
/* Moves produced bytes to the BIO, at most `limit`; true when none are left. */
static int flush_out(Connection *s, size_t limit) {
    Bio *b = s->bio;
    size_t space = b->capacity - b->written.size;
    size_t n = s->out_rest.size;
    if (n > space) n = space;
    if (n > limit) n = limit;
    append(&b->written, s->out_rest.data, n);
    unsent += (long)n;
    drop_front(&s->out_rest, n);
    return s->out_rest.size == 0;
}
/* Takes what the transport gave into the connection; `some` may leave a part in the BIO. */
static void take_input(Connection *s, int some) {
    Bytes *in = &s->bio->peer->written;
    size_t n = in->size;
    if (n > 1 && some && decide(200, 1)) n = next_random() % n;
    append(&s->unprocessed, in->data, n);
    drop_front(in, n);
    s->input_total += n;
}
static int input_ended(Connection *s) {
    return s->bio->peer->write_ended && s->bio->peer->written.size == 0;
}
static int record_length(Connection *s) {
    if (s->unprocessed.size < 3) return -1;
    size_t n = (size_t)s->unprocessed.data[1] << 8 | s->unprocessed.data[2];
    return s->unprocessed.size < n + 3 ? -1 : (int)n;
}

/* ---- I/O ---- */
static void start_io(Connection *s, const char *name) {
    enter_on(s, K_SSL, name);
    REQUIRE(cleared, "%s without clearing the error queue since the last I/O call", name);
    REQUIRE(queued == 0, "%s with errors in the queue", name);
    cleared = 0;
    REQUIRE(s->bio, "%s without a BIO", name);
    REQUIRE(!s->fatal, "%s after SSL_ERROR_SSL or SSL_ERROR_SYSCALL", name);
    io_calls++;
}
static int answer(Connection *s, int error, int ret) {
    if (tracing) say("  library: error %d\n", error);
    s->error = error;
    s->awaiting_ret = ret;
    awaiting = s;
    if (error == ERR_SSL || error == ERR_SYSCALL) {
        s->fatal = 1;
        fatal_answers++;
        /* The queue "may contain more information": any number of entries, none included. */
        leave_errors();
        if (next_random() % 8 == 0) s->verification = 20;
    }
    if (error == ERR_ZERO_RETURN) {
        zero_returns++;
        /* Before the handshake has ended there is no end of data to report, only a failure. */
        if (!s->connected) fatal_answers++;
    }
    if (error != ERR_WANT_READ && error != ERR_WANT_WRITE) failed_answers++;
    return ret;
}
/* A success may leave entries behind, which the next I/O call has to clear. */
static void stale(void) {
    if (decide(50, 1)) push_errors(1);
}
int SSL_get_error(Connection *s, int ret) {
    check(s, K_SSL, "SSL_get_error");
    atomic_fetch_add_explicit(&total_calls, 1, memory_order_relaxed);
    REQUIRE(awaiting == s, "SSL_get_error that follows no failed call on this connection");
    REQUIRE(ret == s->awaiting_ret, "SSL_get_error with %d for a call that returned %d", ret, s->awaiting_ret);
    awaiting = NULL;
    return s->error;
}

static const unsigned char filler[4] = {'h', 's', 'h', 's'};

/* Says that a peer was accepted, with its last flight still to be sent. */
int SSL_accept(Connection *s) {
    start_io(s, "SSL_accept");
    REQUIRE(s->ctx->server, "SSL_accept on a client's context");
    REQUIRE(s->certs_cleared, "SSL_accept with the configuration's certificates");
    emit(s, 'H', filler, sizeof(filler));
    flush_out(s, SIZE_MAX);
    return 1;
}
void SSL_certs_clear(Connection *s) {
    enter_on(s, K_SSL, "SSL_certs_clear");
    REQUIRE(s->ctx->server, "SSL_certs_clear on a client's connection");
    s->certs_cleared = 1;
}
int SSL_connect(Connection *s) {
    start_io(s, "SSL_connect");
    REQUIRE(!s->ctx->server, "SSL_connect on a server's context");
    REQUIRE(s->flags_set && s->cleared_time && s->sni == !s->ip, "SSL_connect before the checks are set");
    int way = planned(F_CONNECT);
    if (way == W_NONE) {
        static const int ways[] = {W_WANT_WRITE, W_WANT_WRITE, W_SSL, W_SYSCALL, W_ZERO, W_SSL_ZERO,
                                   W_SYSCALL_ZERO};
        int chosen = decide(60, 7);
        if (chosen) way = ways[chosen - 1];
    }
    switch (way) {
    case W_SSL: return answer(s, ERR_SSL, -1);
    case W_SYSCALL: return answer(s, ERR_SYSCALL, -1);
    case W_SSL_ZERO: return answer(s, ERR_SSL, 0);
    case W_SYSCALL_ZERO: return answer(s, ERR_SYSCALL, 0);
    case W_ZERO: return answer(s, ERR_ZERO_RETURN, 0);
    default: break;
    }
    REQUIRE(!s->connected || s->out_rest.size == 0, "SSL_connect with records stuck");
    if (!s->sent_flight) {
        emit(s, 'H', filler, sizeof(filler));
        s->sent_flight = 1;
    }
    if (way == W_WANT_WRITE) {
        if (s->out_rest.size == 0) emit(s, 'N', filler, sizeof(filler));
        flush_out(s, 1 + next_random() % s->out_rest.size);
        return answer(s, ERR_WANT_WRITE, -1);
    }
    if (!flush_out(s, SIZE_MAX)) return answer(s, ERR_WANT_WRITE, -1);
    take_input(s, 1);
    for (;;) {
        int n;
        while (!s->got_flight && (n = record_length(s)) >= 0) {
            if (s->unprocessed.data[0] == 'H') s->got_flight = 1;
            drop_front(&s->unprocessed, (size_t)n + 3);
        }
        /* Part of the flight was left in the BIO: the library looks at it before asking for more. */
        if (s->got_flight || s->bio->peer->written.size == 0) break;
        take_input(s, 0);
    }
    /* WANT_READ means that not enough has arrived: never once the flight is whole. */
    if (!s->got_flight) {
        if (input_ended(s)) return answer(s, ERR_SSL, -1);
        return answer(s, ERR_WANT_READ, -1);
    }
    if (tracing) say("  library: handshake done\n");
    s->connected = 1;
    handshakes++;
    /* The handshake is done in the library with its last output still to be sent, as TLS 1.3's
     * Finished is. Rarely there is none. */
    if (!decide(100, 1)) {
        emit(s, 'N', filler, sizeof(filler));
        flush_out(s, SIZE_MAX);
    }
    s->version = decide(100, 2);
    s->id_length = decide(200, 1) ? 0 : 1 + (unsigned)(next_random() % 32);
    for (unsigned i = 0; i < s->id_length; i++) s->id[i] = (char)(i * 7 + 1);
    stale();
    return 1;
}

/* A fatal error after which the library has an alert queued for the peer. */
static int fatal_alert(Connection *s, int ret) {
    emit(s, 'A', filler, 2);
    flush_out(s, SIZE_MAX);
    return answer(s, ERR_SSL, ret);
}

int SSL_read_ex(Connection *s, void *output, size_t length, size_t *read_out) {
    start_io(s, "SSL_read_ex");
    REQUIRE(s->connected, "SSL_read_ex before the handshake ended");
    REQUIRE(s->verify_asked && s->certificate_asked && s->name_asked,
            "SSL_read_ex before the peer was checked");
    REQUIRE(length > 0 && length <= 16384 && output && read_out, "SSL_read_ex without room");
    REQUIRE(!(s->write_pending && s->write_wants_write),
            "SSL_read_ex while a write waits for SSL_ERROR_WANT_WRITE to be retried");
    int way = planned(F_READ);
    if (way == W_NONE) {
        static const int ways[] = {W_WANT_WRITE, W_WANT_WRITE, W_WANT_WRITE, W_SSL, W_SYSCALL, W_ZERO};
        int chosen = decide(30, 6);
        if (chosen) way = ways[chosen - 1];
    }
    /* A failed call promises nothing about the buffer. */
    if (way) memset(output, 0xAA, length);
    switch (way) {
    case W_SSL: return answer(s, ERR_SSL, 0);
    case W_ALERT: return fatal_alert(s, 0);
    case W_SYSCALL: return answer(s, ERR_SYSCALL, 0);
    case W_ZERO: s->got_close = 1; s->plain.size = 0; return answer(s, ERR_ZERO_RETURN, 0);
    case W_WANT_WRITE:
        emit(s, 'U', filler, sizeof(filler));
        /* Always short of the whole: the rest goes with the retry. */
        flush_out(s, 1 + next_random() % (s->out_rest.size - 1));
        return answer(s, ERR_WANT_WRITE, 0);
    default: break;
    }
    if (!flush_out(s, SIZE_MAX)) {
        memset(output, 0xAA, length);
        return answer(s, ERR_WANT_WRITE, 0);
    }
    take_input(s, 1);
    for (;;) {
        int n;
        while (s->plain.size == 0 && !s->got_close && (n = record_length(s)) >= 0) {
            if (s->unprocessed.data[0] == 'D') append(&s->plain, s->unprocessed.data + 3, (size_t)n);
            if (s->unprocessed.data[0] == 'C') s->got_close = 1;
            drop_front(&s->unprocessed, (size_t)n + 3);
        }
        /* Part of a record was left in the BIO: the library looks at it before asking for more. */
        if (s->plain.size || s->got_close || s->bio->peer->written.size == 0) break;
        take_input(s, 0);
    }
    if (s->plain.size) {
        /* Spurious WANT_READ with a whole record at hand is not documented under AUTO_RETRY. */
        size_t k = length < s->plain.size ? length : s->plain.size;
        if (k > 1 && decide(100, 1)) k = 1 + next_random() % (k - 1);
        memcpy(output, s->plain.data, k);
        drop_front(&s->plain, k);
        *read_out = k;
        if (tracing) say("  library: read %zu\n", k);
        stale();
        return 1;
    }
    memset(output, 0xAA, length);
    if (s->got_close) return answer(s, ERR_ZERO_RETURN, 0);
    if (way == W_WANT_READ) return answer(s, ERR_WANT_READ, 0);
    if (input_ended(s)) return answer(s, ERR_SSL, 0);
    return answer(s, ERR_WANT_READ, 0);
}

int SSL_write_ex(Connection *s, const void *input, size_t length, size_t *written) {
    start_io(s, "SSL_write_ex");
    REQUIRE(s->connected, "SSL_write_ex before the handshake ended");
    REQUIRE(s->verify_asked && s->certificate_asked && s->name_asked,
            "SSL_write_ex before the peer was checked");
    REQUIRE(!s->sent_close, "SSL_write_ex after SSL_shutdown");
    REQUIRE(!s->write_refused, "SSL_write_ex again after it answered ZERO_RETURN");
    REQUIRE(length > 0 && length <= 16384 && input && written, "SSL_write_ex of no or too many bytes");
    if (s->write_pending) {
        REQUIRE(input == s->write_pointer && length == s->write_length
                        && !memcmp(input, s->frozen, length),
                "SSL_write_ex repeated with other arguments");
    } else {
        s->write_pointer = input;
        s->write_length = length;
        s->frozen = realloc(s->frozen, length);
        REQUIRE(s->frozen, "out of memory in the stand-in");
        memcpy(s->frozen, input, length);
        s->write_pending = 1;
        s->write_emitted = 0;
    }
    int way = planned(F_WRITE);
    if (way == W_NONE) {
        static const int ways[] = {W_WANT_READ, W_WANT_READ, W_WANT_WRITE, W_WANT_WRITE, W_WANT_WRITE,
                                   W_SSL, W_SYSCALL, W_ZERO};
        int chosen = decide(40, 8);
        if (chosen) way = ways[chosen - 1];
    }
    s->write_wants_write = 0;
    switch (way) {
    case W_SSL: return answer(s, ERR_SSL, 0);
    case W_ALERT: return fatal_alert(s, 0);
    case W_SYSCALL: return answer(s, ERR_SYSCALL, 0);
    case W_ZERO: s->got_close = 1; s->write_refused = 1; return answer(s, ERR_ZERO_RETURN, 0);
    default: break;
    }
    if (s->want_input) {
        take_input(s, 0);
        if (s->input_total == s->wanted_at) {
            if (input_ended(s)) return answer(s, ERR_SSL, 0);
            return answer(s, ERR_WANT_READ, 0);
        }
        s->want_input = 0;
    } else if (way == W_WANT_READ && !s->write_emitted) {
        take_input(s, 0);
        s->want_input = 1;
        s->wanted_at = s->input_total;
        flush_out(s, SIZE_MAX);
        return answer(s, ERR_WANT_READ, 0);
    }
    if (!s->write_emitted) {
        emit(s, 'D', s->frozen, length);
        s->write_emitted = 1;
    }
    if (way == W_WANT_WRITE && s->out_rest.size) {
        /* Part of the record goes out, perhaps all of it. */
        flush_out(s, 1 + next_random() % s->out_rest.size);
        s->write_wants_write = 1;
        return answer(s, ERR_WANT_WRITE, 0);
    }
    if (!flush_out(s, SIZE_MAX)) {
        s->write_wants_write = 1;
        return answer(s, ERR_WANT_WRITE, 0);
    }
    if (tracing) say("  library: wrote %zu\n", length);
    s->write_pending = 0;
    *written = length;
    stale();
    return 1;
}

int SSL_shutdown(Connection *s) {
    start_io(s, "SSL_shutdown");
    REQUIRE(s->connected, "SSL_shutdown during the handshake");
    REQUIRE(!(s->write_pending && s->write_wants_write),
            "SSL_shutdown while a write waits for SSL_ERROR_WANT_WRITE to be retried");
    int way = planned(F_SHUTDOWN);
    if (way == W_NONE) {
        static const int ways[] = {W_WANT_READ, W_WANT_WRITE, W_WANT_WRITE, W_SSL, W_SYSCALL};
        int chosen = decide(60, 5);
        if (chosen) way = ways[chosen - 1];
    }
    switch (way) {
    case W_SSL: return answer(s, ERR_SSL, -1);
    case W_ALERT: return fatal_alert(s, -1);
    case W_SYSCALL: return answer(s, ERR_SYSCALL, -1);
    case W_WANT_READ: shutdown_wants_input++; return answer(s, ERR_WANT_READ, -1);
    default: break;
    }
    if (!s->sent_close) {
        emit(s, 'C', filler, 0);
        s->sent_close = 1;
    }
    if (way == W_WANT_WRITE) {
        if (s->out_rest.size == 0) return answer(s, ERR_WANT_WRITE, -1);
        flush_out(s, 1 + next_random() % s->out_rest.size);
        return answer(s, ERR_WANT_WRITE, -1);
    }
    if (!flush_out(s, SIZE_MAX)) return answer(s, ERR_WANT_WRITE, -1);
    return s->got_close ? 1 : 0;
}

/* ---- what a connection says about itself ---- */
long SSL_get_verify_result(Connection *s) {
    enter_on(s, K_SSL, "SSL_get_verify_result");
    /* Asked again while a failure is reported, which must not count as another. */
    int first = s->connected && !s->verify_asked;
    s->verify_asked |= s->connected;
    if (planned(F_VERIFY) || (first && decide(3, 1))) {
        if (first) fatal_answers++;
        if (s->connected) s->bio->peer_refused = 1;
        return 20;
    }
    return s->verification;
}
void *SSL_get0_peer_certificate(Connection *s) {
    enter_on(s, K_SSL, "SSL_get0_peer_certificate");
    s->certificate_asked |= s->connected;
    if (refuses(F_PEER_CERT)) {
        if (s->connected) s->bio->peer_refused = 1;
        return NULL;
    }
    return s;
}
/* The second look at the name, which gets the connection as its certificate. */
static int check_name(Connection *s, const char *call) {
    enter_on(s, K_SSL, call);
    REQUIRE(s->connected && s->certificate_asked, "%s without a certificate to look at", call);
    s->name_asked = 1;
    if (refuses(F_CHECK_NAME)) {
        s->bio->peer_refused = 1;
        /* No match, or no answer. */
        return next_random() % 2 ? 0 : -1;
    }
    return 1;
}
int X509_check_host(Connection *s, const char *name, size_t length, unsigned int flags,
        char **peer) {
    REQUIRE(flags == (0x4 | 0x20) && !peer && !s->ip && length == strlen(name)
                    && !strcmp(name, s->host), "X509_check_host for another name or with other flags");
    return check_name(s, "X509_check_host");
}
int X509_check_ip(Connection *s, const unsigned char *ip, size_t length, unsigned int flags) {
    REQUIRE(flags == (0x4 | 0x20) && s->ip && length == s->address_length
                    && !memcmp(ip, s->address, length),
            "X509_check_ip for another address or with other flags");
    return check_name(s, "X509_check_ip");
}
const char *X509_verify_cert_error_string(long code) {
    entered("X509_verify_cert_error_string");
    REQUIRE(code == 20 || code == 62 || code == 64, "a verify result nobody gave");
    return "stand-in issuer answer";
}
static const char cipher_standard, cipher_custom;
void *SSL_get_current_cipher(Connection *s) {
    enter_on(s, K_SSL, "SSL_get_current_cipher");
    REQUIRE(s->connected, "SSL_get_current_cipher without a session");
    return (void *)(planned(F_STANDARD_NAME) || decide(100, 1) ? &cipher_custom : &cipher_standard);
}
const char *SSL_CIPHER_standard_name(const void *cipher) {
    entered("SSL_CIPHER_standard_name");
    REQUIRE(cipher == &cipher_standard || cipher == &cipher_custom, "the name of no cipher");
    return cipher == &cipher_custom ? NULL : "TLS_AES_128_GCM_SHA256";
}
const char *SSL_CIPHER_get_name(const void *cipher) {
    entered("SSL_CIPHER_get_name");
    REQUIRE(cipher == &cipher_custom, "the OpenSSL name of another cipher");
    return "TLS_STANDIN_CUSTOM";
}
const char *SSL_get_version(Connection *s) {
    enter_on(s, K_SSL, "SSL_get_version");
    static const char *const names[] = {"TLSv1.3", "TLSv1.2", "unknown"};
    if (planned(F_VERSION)) return names[2];
    return names[s->version];
}
void *SSL_get_session(Connection *s) {
    enter_on(s, K_SSL, "SSL_get_session");
    REQUIRE(s->connected, "SSL_get_session before the handshake ended");
    return &s->session_marker;
}
const unsigned char *SSL_SESSION_get_id(const void *session, unsigned int *length) {
    entered("SSL_SESSION_get_id");
    const Connection *s = (const Connection *)((const char *)session - offsetof(Connection, session_marker));
    check(s, K_SSL, "SSL_SESSION_get_id");
    REQUIRE(length, "SSL_SESSION_get_id without a length");
    *length = planned(F_SESSION_ID) ? 0 : s->id_length;
    return (const unsigned char *)s->id;
}
int SSL_pending(Connection *s) {
    enter_on(s, K_SSL, "SSL_pending");
    if (planned(F_PENDING)) return 0;
    return (int)s->plain.size;
}

/* ---- control, for the driver only ---- */
/* Whether a whole data record, or the rest of one, is there for a read. */
static int data_at_hand(const Connection *s) {
    if (s->plain.size) return 1;
    Bytes all = {0};
    append(&all, s->unprocessed.data, s->unprocessed.size);
    append(&all, s->bio->peer->written.data, s->bio->peer->written.size);
    int found = 0;
    for (size_t at = 0; at + 3 <= all.size && !found;) {
        size_t n = (size_t)all.data[at + 1] << 8 | all.data[at + 2];
        if (at + 3 + n > all.size) break;
        found = all.data[at] == 'D';
        at += 3 + n;
    }
    free(all.data);
    return found;
}
static void *watch(void *unused) {
    (void)unused;
    for (;;) {
        sleep(1);
        struct timespec now;
        clock_gettime(CLOCK_MONOTONIC, &now);
        long since = atomic_load(&started_at);
        if (since && now.tv_sec - since > SEQUENCE_SECONDS) {
            say("stand-in: seed %lld: hung: no end after %d s\n", seed_now, SEQUENCE_SECONDS);
            _exit(96);
        }
    }
    return NULL;
}
static void crashed(int number) {
    say("stand-in: seed %lld: signal %d\n", seed_now, number);
    _exit(95);
}
/* Starts a sequence: `permille` is how far from the clean run it goes, 0 for not at all. */
void tls_sim_begin(long long seed, int permille) {
    static int watching;
    if (!watching) {
        pthread_t thread;
        watching = 1;
        signal(SIGSEGV, crashed);
        signal(SIGFPE, crashed);
        if (pthread_create(&thread, NULL, watch, NULL)) BROKEN("no watchdog thread");
        pthread_detach(thread);
        tracing = getenv("TLS_SIM_TRACE") != NULL;
    }
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    atomic_store(&started_at, now.tv_sec);
    seed_now = seed;
    rng_state = (uint64_t)seed * 0x2545f4914f6cdd1dULL + 17;
    random_permille = permille;
    decisions = 0;
    calls_in_sequence = 0;
    io_calls = handshakes = 0;
    shutdown_wants_input = send_failures = 0;
    muted_count = 0;
    memset(counts, 0, sizeof(counts));
    plan_fn = -1;
    plan_hit = 0;
    fatal_answers = failed_answers = zero_returns = 0;
    queued = 0;
    depth = -1;
    newest = NULL;
}
void tls_sim_mute(long long index) {
    if (muted_count < (int)(sizeof(muted) / sizeof(muted[0]))) muted[muted_count++] = (unsigned long)index;
}
void tls_sim_plan(int fn, long long ordinal, int way) {
    plan_fn = fn;
    plan_ordinal = (unsigned long)ordinal;
    plan_way = way;
}
void tls_sim_depth(int entries) { depth = entries; }
long long tls_sim_value(int which) {
    switch (which) {
    case 0: return live[K_SSL] + live[K_BIO];
    case 1: return (long long)fatal_answers;
    case 2: return (long long)zero_returns;
    case 3: return (long long)decisions;
    case 4: return plan_hit;
    case 5: return (long long)atomic_load(&total_calls);
    case 6: return (long long)failed_answers;
    case 7: return unsent;
    case 8: return (long long)io_calls;
    case 9: return (long long)handshakes;
    case 10: return (long long)shutdown_wants_input;
    case 11: return (long long)send_failures;
    case 12: return newest && !newest->h.dead && newest->bio && !newest->fatal && data_at_hand(newest);
    case 13: return newest && !newest->h.dead && newest->bio && !newest->fatal && newest->want_input
                    && newest->input_total + newest->bio->peer->written.size > newest->wanted_at;
    case 14: return queued;
    case 15: return live[K_CTX];
    default: return -1;
    }
}
long long tls_sim_count(int fn) { return (long long)counts[fn]; }
__attribute__((destructor)) static void at_exit(void) {
    /* Each side keeps its one context for the life of the process. */
    if (live[K_SSL] || live[K_BIO] || side_contexts[0] > 1 || side_contexts[1] > 1) {
        say("stand-in: seed %lld: at exit %ld connections, %ld BIOs, %ld contexts not given back\n",
            seed_now, live[K_SSL], live[K_BIO], live[K_CTX]);
        abort();
    }
}
