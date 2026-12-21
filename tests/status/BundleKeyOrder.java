import java.io.IOException;
import java.io.StringReader;
import java.util.PropertyResourceBundle;

/** The order of a resource bundle's keys, for bundles of 7, 12 and 24 of them. */
public class BundleKeyOrder {
    public static void main(String[] args) throws IOException {
        String[] keys = ("pear fig apple plum cherry lime date mango grape melon peach quince "
                + "kiwi guava papaya lemon orange banana olive currant damson medlar sloe loquat").split(" ");
        for (int count : new int[] {7, 12, 24}) {
            StringBuilder file = new StringBuilder();
            for (int i = 0; i < count; i++) {
                file.append(keys[i]).append('=').append(i).append('\n');
            }
            PropertyResourceBundle bundle = new PropertyResourceBundle(new StringReader(file.toString()));
            System.out.println(bundle.keySet());
            System.out.println(String.join(" ", java.util.Collections.list(bundle.getKeys())));
        }
    }
}
