package app;

import java.util.Locale;
import java.util.ResourceBundle;

/** A Norwegian lookup in a process where nothing is cached yet. */
public class HistoryFresh {
    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        ResourceBundle no = ResourceBundle.getBundle("app.msg.N", Locale.of("no", "NO"));
        System.out.println("no_NO -> [" + no.getLocale() + "] k=" + no.getString("k") + " nb_only="
                + (no.containsKey("nb_only") ? no.getString("nb_only") : "-"));
    }
}
