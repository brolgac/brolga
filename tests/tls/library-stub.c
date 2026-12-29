/* Test-only symbol table. This implements no cryptographic operation. */
#ifndef TEST_MAJOR
#define TEST_MAJOR 4
#endif
#ifndef TEST_TEXT
#define TEST_TEXT "OpenSSL test library"
#endif

#ifdef TEST_UNRESOLVED
/* A function that no library has: the loader refuses this one only when it binds everything. */
void test_missing_function(void);
void test_uses_it(void) { test_missing_function(); }
#endif

unsigned int OPENSSL_version_major(void) {
    return TEST_MAJOR;
}

const char *OpenSSL_version(int detail) {
    (void)detail;
    return TEST_TEXT;
}
