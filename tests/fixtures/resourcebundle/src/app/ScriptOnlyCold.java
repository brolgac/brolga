package app;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * A script-only locale and the root locale name the same properties file. The first lookup in a
 * fresh process asks for the script-only locale.
 */
public class ScriptOnlyCold {
    public static void main(String[] args) {
        ResourceBundle script = ResourceBundle.getBundle("app.msg.Only", Locale.forLanguageTag("und-Latn"));
        System.out.println("und-Latn -> [" + script.getLocale().toLanguageTag() + "] absent=" + script.containsKey("absent")
                + " k=" + script.getString("k"));
        ResourceBundle root = ResourceBundle.getBundle("app.msg.Only", Locale.ROOT);
        System.out.println("root -> [" + root.getLocale().toLanguageTag() + "] absent=" + root.containsKey("absent")
                + " same=" + (root == script));
    }
}
