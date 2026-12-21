import java.util.IllformedLocaleException;
import java.util.Locale;

public class LocaleTagExtensions491 {
    static void print(Locale locale) {
        System.out.println(locale.toLanguageTag() + " | " + locale.getVariant()
                + " | x=" + locale.getExtension('x')
                + " z=" + locale.getExtension('z')
                + " b=" + locale.getExtension('b'));
    }

    public static void main(String[] args) {
        print(Locale.forLanguageTag("en-z-ab-x-hi"));
        print(Locale.forLanguageTag("en-a-xy-a-ab-b-cd"));
        print(new Locale.Builder().setLanguage("en").setExtension('x', "lvariant-Ab").build());
        var builder = new Locale.Builder().setLanguage("en").setVariant("POSIX");
        print(builder.setExtension('x', "foo-lvariant-Ab").build());
        print(builder.setExtension('x', "bar").build());
        print(builder.setExtension('x', "lvariant-cd").build());
        print(builder.setVariant("1996").build());
        print(builder.setExtension('x', null).build());
        print(builder.setLanguageTag("en-x-lvariant-Ab").build());
        print(builder.setExtension('x', "bar").build());
        for (String tag : new String[]{"en-x-lvariant-Ab", "en-A", "en-a-abcdefghi", "en-x-abc-"}) {
            try {
                print(new Locale.Builder().setLanguageTag(tag).build());
            } catch (IllformedLocaleException e) {
                System.out.println(tag + ": " + e.getMessage());
            }
        }
    }
}
