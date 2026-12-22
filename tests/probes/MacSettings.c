/*
 * Facts for issue 526 that Java cannot show: where the system keeps the version, temporary folder,
 * locale and zone, and which composition of file names CoreFoundation applies.
 *
 * cc -o mac-settings MacSettings.c -framework CoreFoundation && ./mac-settings
 *
 * It reads settings and writes nothing. Lines that begin "private." describe this Mac's locale.
 * The script compares them and keeps them out of the file to post.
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
    for (; *value != 0 && *value != '@'; value++) {
        unsigned char c = (unsigned char)*value;
        putchar(islower(c) ? 'l' : isupper(c) ? 'U' : isdigit(c) ? '9' : c);
    }
    printf("%s\n", *value == '@' ? "@keywords" : "");
}

static void text(const char *label, CFStringRef value) {
    char bytes[256];
    if (value == NULL || !CFStringGetCString(value, bytes, sizeof bytes, kCFStringEncodingUTF8)) {
        printf("private.%s = \n", label);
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
    printf("nfc.%x =", code);
    for (int i = 0; i < 2; i++) {
        CFStringNormalize(value, forms[i]);
        printf(" %s", labels[i]);
        for (CFIndex at = 0; at < CFStringGetLength(value); at++) {
            printf(" %04x", CFStringGetCharacterAtIndex(value, at));
        }
    }
    printf("\n");
    CFRelease(value);
}

int main(int argc, char **argv) {
    const char *set = setlocale(LC_ALL, "");
    printf("codeset.setlocale = %s\n", set == NULL ? "refused" : "accepted");
    printf("codeset.nl_langinfo = %s\n", nl_langinfo(CODESET));
    if (argc > 1 && strcmp(argv[1], "codeset") == 0) {
        return 0;
    }

    char version[64] = "";
    size_t size = sizeof version;
    if (sysctlbyname("kern.osproductversion", version, &size, NULL, 0) != 0) {
        strcpy(version, "failed");
    }
    printf("version.kern.osproductversion = %s\n", version);
    struct utsname names;
    if (uname(&names) == 0) {
        printf("version.uname = %s %s %s\n", names.sysname, names.release, names.machine);
    }

    char folder[1024];
    size_t length = confstr(_CS_DARWIN_USER_TEMP_DIR, folder, sizeof folder);
    const char *variable = getenv("TMPDIR");
    if (length > 1 && length <= sizeof folder) {
        printf("temporary.confstr = %s, ends with slash %d, equals TMPDIR %d, writable %d\n",
               strncmp(folder, "/var/folders/", 13) == 0 ? "under /var/folders" : "elsewhere",
               folder[length - 2] == '/', variable != NULL && strcmp(folder, variable) == 0,
               access(folder, W_OK) == 0);
    } else {
        printf("temporary.confstr = failed\n");
    }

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
    printf("zone.CFTimeZone-is-localtime-link-tail = %d\n", tail != NULL && strcmp(tail + 9, name) == 0);

    const unsigned codes[] = {0x212b, 0x2126, 0xf900, 0x0958, 0x1e9b, 0xac00};
    for (size_t i = 0; i < sizeof codes / sizeof *codes; i++) {
        composed(codes[i]);
    }
    return 0;
}
