// Preloaded into TlsLowMemory.java: OpenSSL's allocations go through CRYPTO_set_mem_functions, which
// it documents, and fail where the program asks for it. No other allocation is touched.
#define _GNU_SOURCE
#include <assert.h>
#include <dlfcn.h>
#include <stddef.h>
#include <stdlib.h>

// The allocation to fail, counted from the last tls_fail_at, or 0 for none.
static long target;
// Whether every one after it fails too.
static int onward;
static long made;
static unsigned long version;

static int fails(void) {
    made++;
    return target && (made == target || (onward && made > target));
}

static void *allocate(size_t size, const char *file, int line) {
    (void)file; (void)line;
    return fails() ? NULL : malloc(size);
}

static void *resize(void *block, size_t size, const char *file, int line) {
    (void)file; (void)line;
    if (size == 0) {
        free(block);
        return NULL;
    }
    return fails() ? NULL : realloc(block, size);
}

static void release(void *block, const char *file, int line) {
    (void)file; (void)line;
    free(block);
}

void tls_fail_at(long allocation, int and_after) {
    target = allocation;
    onward = and_after;
    made = 0;
}

long tls_allocations(void) { return made; }

// As OpenSSL_version_num gives it: 0x30500000 is 3.5.0.
long tls_version(void) { return (long)version; }

__attribute__((constructor)) static void start(void) {
    // The order in which the program looks for the library.
    void *library = dlopen("libcrypto.so.4", RTLD_NOW | RTLD_GLOBAL);
    if (!library) library = dlopen("libcrypto.so.3", RTLD_NOW | RTLD_GLOBAL);
    assert(library);
    int (*set)(void *(*)(size_t, const char *, int), void *(*)(void *, size_t, const char *, int),
               void (*)(void *, const char *, int)) = dlsym(library, "CRYPTO_set_mem_functions");
    assert(set && set(allocate, resize, release) == 1);
    unsigned long (*number)(void) = dlsym(library, "OpenSSL_version_num");
    assert(number);
    version = number();
}
