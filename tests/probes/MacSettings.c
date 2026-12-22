/*
 * Facts for issue 526 that Java cannot show: where the system keeps the version, temporary folder,
 * locale and zone, and which composition of file names CoreFoundation applies.
 *
 * cc -o mac-settings MacSettings.c -framework CoreFoundation && ./mac-settings MODE
 *
 * MODE is "settings", "codeset" or "tmpdir". It reads settings and writes nothing. A line that
 * begins "private." describes this Mac. The report compares it and never posts it.
 */
#include <CoreFoundation/CoreFoundation.h>
#include <ctype.h>
#include <langinfo.h>
#include <locale.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/sysctl.h>
#include <sys/utsname.h>
#include <unistd.h>

/* The form of a locale name, with its letters and digits replaced. */
static void shape(const char *label, const char *value) {
    printf("%s.shape = ", label);
    if (*value == 0) {
        printf("empty");
    }
    for (; *value != 0 && *value != '@'; value++) {
        unsigned char c = (unsigned char)*value;
        putchar(islower(c) ? 'l' : isupper(c) ? 'U' : isdigit(c) ? '9' : c);
    }
    printf("%s\n", *value == '@' ? "@keywords" : "");
}

static void text(const char *label, CFStringRef value) {
    char bytes[256];
    if (value == NULL || !CFStringGetCString(value, bytes, sizeof bytes, kCFStringEncodingUTF8)) {
        printf("# no %s locale\n", label);
        return;
    }
    printf("private.%s = %s\n", label, bytes);
    shape(label, bytes);
}

static void composed(unsigned code) {
    UniChar name[2] = {'x', (UniChar)code};
    CFMutableStringRef value = CFStringCreateMutable(NULL, 0);
    CFStringAppendCharacters(value, name, 2);
    const CFStringNormalizationForm forms[] = {kCFStringNormalizationFormD, kCFStringNormalizationFormC};
    const char *labels[] = {"decomposed", "then-composed"};
    for (int i = 0; i < 2; i++) {
        CFStringNormalize(value, forms[i]);
        printf("nfc.%x.%s =", code, labels[i]);
        for (CFIndex at = 0; at < CFStringGetLength(value); at++) {
            printf(" %04x", CFStringGetCharacterAtIndex(value, at));
        }
        printf("\n");
    }
    CFRelease(value);
}

/* The user's own temporary folder, compared with TMPDIR. Trailing slashes do not count. */
static void temporary(void) {
    char folder[1024];
    size_t length = confstr(_CS_DARWIN_USER_TEMP_DIR, folder, sizeof folder);
    if (length <= 1 || length > sizeof folder) {
        printf("temporary.confstr = failed\n");
        return;
    }
    printf("private.confstr = %s\n", folder);
    printf("temporary.confstr-ends-with-slash = %s\n", folder[length - 2] == '/' ? "yes" : "no");
    printf("temporary.confstr-under-var-folders = %s\n",
           strncmp(folder, "/var/folders/", 13) == 0 ? "yes" : "no");
    printf("temporary.confstr-writable = %s\n", access(folder, W_OK) == 0 ? "yes" : "no");
    const char *variable = getenv("TMPDIR");
    int same = 0;
    if (variable != NULL) {
        size_t a = strlen(folder), b = strlen(variable);
        while (a > 1 && folder[a - 1] == '/') {
            a--;
        }
        while (b > 1 && variable[b - 1] == '/') {
            b--;
        }
        same = a == b && strncmp(folder, variable, a) == 0;
    }
    printf("temporary.confstr-is-TMPDIR = %s\n", same ? "yes" : "no");
}

int main(int argc, char **argv) {
    const char *mode = argc > 1 ? argv[1] : "";
    setvbuf(stdout, NULL, _IOLBF, 0);
    if (strcmp(mode, "tmpdir") == 0) {
        temporary();
        return 0;
    }
    const char *set = setlocale(LC_ALL, "");
    if (strcmp(mode, "codeset") == 0) {
        printf("codeset.setlocale = %s\n", set == NULL ? "refused" : "accepted");
        printf("codeset.nl_langinfo = %s\n", nl_langinfo(CODESET));
        return 0;
    }
    if (strcmp(mode, "settings") != 0) {
        fprintf(stderr, "usage: mac-settings settings|codeset|tmpdir\n");
        return 2;
    }

    char version[64] = "";
    size_t size = sizeof version;
    if (sysctlbyname("kern.osproductversion", version, &size, NULL, 0) != 0) {
        strcpy(version, "failed");
    }
    printf("version.kern.osproductversion = %s\n", version);
    struct utsname names;
    if (uname(&names) == 0) {
        printf("version.uname.sysname = %s\n", names.sysname);
        printf("version.uname.machine = %s\n", names.machine);
    }
    temporary();

    CFArrayRef languages = CFLocaleCopyPreferredLanguages();
    text("preferred", languages != NULL && CFArrayGetCount(languages) > 0
                          ? (CFStringRef)CFArrayGetValueAtIndex(languages, 0)
                          : NULL);
    CFLocaleRef current = CFLocaleCopyCurrent();
    text("current", current == NULL ? NULL : CFLocaleGetIdentifier(current));

    char link[1024];
    ssize_t n = readlink("/etc/localtime", link, sizeof link - 1);
    link[n < 0 ? 0 : n] = 0;
    CFTimeZoneRef zone = CFTimeZoneCopySystem();
    char name[256] = "";
    if (zone != NULL) {
        CFStringGetCString(CFTimeZoneGetName(zone), name, sizeof name, kCFStringEncodingUTF8);
    }
    const char *tail = strstr(link, "zoneinfo/");
    printf("zone.CFTimeZone-is-localtime-link-tail = %s\n",
           tail != NULL && strcmp(tail + 9, name) == 0 ? "yes" : "no");

    const unsigned codes[] = {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00};
    for (size_t i = 0; i < sizeof codes / sizeof *codes; i++) {
        composed(codes[i]);
    }
    return 0;
}
