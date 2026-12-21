package app;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.function.Supplier;

/** Lookups that depend on a locale's script, and on a default locale that has one. */
public class ScriptBundles {
    static void look(Locale locale, Supplier<ResourceBundle> lookup) {
        try {
            ResourceBundle bundle = lookup.get();
            System.out.println(locale + " -> [" + bundle.getLocale() + "] k=" + bundle.getString("k"));
        } catch (MissingResourceException e) {
            System.out.println(locale + " -> missing");
        }
    }

    public static void main(String[] args) {
        System.out.println("default [" + Locale.getDefault() + "]");
        look(Locale.getDefault(), () -> ResourceBundle.getBundle("app.msg.Sr"));
        {
            Locale locale = Locale.forLanguageTag("sr-Latn-RS");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Sr", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("sr-Latn");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Sr", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("sr-Cyrl-RS");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Sr", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("sr-RS");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Sr", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-TW");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-HK");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-Hant");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-Hans");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-SG");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
        {
            Locale locale = Locale.forLanguageTag("zh-US");
            look(locale, () -> ResourceBundle.getBundle("app.msg.Zh", locale));
        }
    }
}
