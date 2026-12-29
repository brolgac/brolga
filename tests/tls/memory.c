/* Measurement only: documented CRYPTO_set_mem_functions, no Java/C upcalls. */
#define _GNU_SOURCE
#include <assert.h>
#include <dlfcn.h>
#include <stdatomic.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>

typedef union Header { max_align_t alignment; size_t size; } Header;
static _Atomic size_t live;
static void *allocate(size_t size, const char *file, int line) {
    (void)file; (void)line;
    if (size > SIZE_MAX - sizeof(Header)) return NULL;
    Header *p = malloc(sizeof(Header) + size);
    if (!p) return NULL;
    p->size = size; atomic_fetch_add(&live, size); return p + 1;
}
static void release(void *pointer, const char *file, int line) {
    (void)file; (void)line;
    if (pointer) { Header *p=(Header *)pointer-1; atomic_fetch_sub(&live,p->size); free(p); }
}
static void *resize(void *pointer, size_t size, const char *file, int line) {
    if (!pointer) return allocate(size,file,line);
    if (!size) { release(pointer,file,line); return NULL; }
    if (size > SIZE_MAX - sizeof(Header)) return NULL;
    Header *p=(Header *)pointer-1;
    size_t old=p->size;
    p=realloc(p,sizeof(Header)+size);
    if (!p) return NULL;
    p->size=size; atomic_fetch_sub(&live,old); atomic_fetch_add(&live,size); return p+1;
}
__attribute__((constructor)) static void begin(void) {
    void *library=dlopen("libcrypto.so.4",RTLD_NOW|RTLD_GLOBAL);
    if (!library) library=dlopen("libcrypto.so.3",RTLD_NOW|RTLD_GLOBAL);
    assert(library);
    int (*set)(void *(*)(size_t,const char *,int),void *(*)(void *,size_t,const char *,int),void (*)(void *,const char *,int)) = dlsym(library,"CRYPTO_set_mem_functions");
    assert(set && set(allocate,resize,release)==1);
}
size_t tls_openssl_live(void) { return atomic_load(&live); }
