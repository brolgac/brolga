package app;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Norwegian lookups that share bundles in different orders. A cached bundle for the requested
 * locale comes back as it is, parent and all; inside a search, a cached bundle whose parent
 * differs from this search's is made again, which changes identity.
 */
public class HistoryAfterNb {
    static String keys(ResourceBundle b) {
        return "[" + b.getLocale() + "] k=" + b.getString("k") + " nb_only="
                + (b.containsKey("nb_only") ? b.getString("nb_only") : "-");
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        ResourceBundle nb = ResourceBundle.getBundle("app.msg.N", Locale.of("nb"));
        System.out.println("nb -> " + keys(nb));
        ResourceBundle no = ResourceBundle.getBundle("app.msg.N", Locale.of("no"));
        System.out.println("no -> " + keys(no));
        ResourceBundle noNo = ResourceBundle.getBundle("app.msg.N", Locale.of("no", "NO"));
        System.out.println("no_NO -> " + keys(noNo) + " same as no=" + (noNo == no));
        ResourceBundle nbAgain = ResourceBundle.getBundle("app.msg.N", Locale.of("nb"));
        System.out.println("nb again -> " + keys(nbAgain) + " same as first nb=" + (nbAgain == nb));
        ResourceBundle noAgain = ResourceBundle.getBundle("app.msg.N", Locale.of("no"));
        System.out.println("no again -> " + keys(noAgain) + " same as no_NO=" + (noAgain == noNo));
        ResourceBundle fr = ResourceBundle.getBundle("app.msg.B", Locale.FRANCE);
        ResourceBundle.getBundle("app.msg.B", Locale.CANADA_FRENCH);
        System.out.println("fr kept after fr_CA=" + (fr == ResourceBundle.getBundle("app.msg.B", Locale.FRENCH)));
    }
}
