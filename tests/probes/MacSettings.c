/*
 * Facts for issue 526 that Java cannot show: where the system keeps the version, temporary folder,
 * locale and zone, and which composition of file names CoreFoundation applies.
 *
 * cc -o mac-settings MacSettings.c -framework CoreFoundation && ./mac-settings MODE
 *
 * MODE is "settings", "codeset" or "tmpdir". It reads settings and writes nothing.
 */
#include <CoreFoundation/CoreFoundation.h>
#include <errno.h>
#include <langinfo.h>
#include <locale.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/sysctl.h>
#include <unistd.h>

static void text(const char *label, CFStringRef value) {
    char bytes[256];
    if (value != NULL && CFStringGetCString(value, bytes, sizeof bytes, kCFStringEncodingUTF8)) {
        printf("%s = %s\n", label, bytes);
    } else {
        printf("%s = failed\n", label);
    }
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

/* The user's own temporary folder, and what TMPDIR says beside it. */
static void temporary(void) {
    char folder[1024];
    size_t length = confstr(_CS_DARWIN_USER_TEMP_DIR, folder, sizeof folder);
    if (length <= 1 || length > sizeof folder) {
        printf("temporary.confstr = failed\n");
        return;
    }
    printf("temporary.confstr = %s\n", folder);
    if (access(folder, W_OK) == 0) {
        printf("temporary.confstr-writable = yes\n");
    } else {
        int error = errno;
        printf("temporary.confstr-writable = errno %d (%s)\n", error, strerror(error));
    }
    const char *variable = getenv("TMPDIR");
    printf("temporary.TMPDIR = %s\n", variable == NULL ? "unset" : variable);
}

static void zone(void) {
    char link[1024];
    ssize_t n = readlink("/etc/localtime", link, sizeof link - 1);
    if (n < 0) {
        int error = errno;
        printf("zone.localtime-link = errno %d (%s)\n", error, strerror(error));
    } else {
        link[n] = 0;
        printf("zone.localtime-link = %s\n", link);
    }
    CFTimeZoneRef system = CFTimeZoneCopySystem();
    text("zone.CFTimeZone", system == NULL ? NULL : CFTimeZoneGetName(system));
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

    char version[64];
    size_t size = sizeof version;
    if (sysctlbyname("kern.osproductversion", version, &size, NULL, 0) == 0) {
        printf("version.kern.osproductversion = %s\n", version);
    } else {
        int error = errno;
        printf("version.kern.osproductversion = errno %d (%s)\n", error, strerror(error));
    }
    temporary();

    CFArrayRef languages = CFLocaleCopyPreferredLanguages();
    text("locale.preferred", languages != NULL && CFArrayGetCount(languages) > 0
                                 ? (CFStringRef)CFArrayGetValueAtIndex(languages, 0)
                                 : NULL);
    CFLocaleRef current = CFLocaleCopyCurrent();
    text("locale.current", current == NULL ? NULL : CFLocaleGetIdentifier(current));
    zone();

    const unsigned codes[] = {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00};
    for (size_t i = 0; i < sizeof codes / sizeof *codes; i++) {
        composed(codes[i]);
    }
    return 0;
}
