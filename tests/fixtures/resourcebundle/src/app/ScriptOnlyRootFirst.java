package app;

import java.util.Locale;
import java.util.ResourceBundle;

/** The root lookup comes first, then the script-only locale that names the same file. */
public class ScriptOnlyRootFirst {
    public static void main(String[] args) {
        ResourceBundle root = ResourceBundle.getBundle("app.msg.Only", Locale.ROOT);
        System.out.println("root -> [" + root.getLocale().toLanguageTag() + "] absent=" + root.containsKey("absent"));
        ResourceBundle script = ResourceBundle.getBundle("app.msg.Only", Locale.forLanguageTag("und-Latn"));
        System.out.println("und-Latn -> [" + script.getLocale().toLanguageTag() + "] absent=" + script.containsKey("absent")
                + " k=" + script.getString("k") + " same=" + (root == script));
    }
}
