package java.nio.file;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringTokenizer;

/**
 * The media types {@code /etc/mime.types} gives file name extensions, read at the first lookup.
 * A table that cannot be read to its end as UTF-8 counts as empty, as on the JVM.
 */
final class HostContentTypes {
    private static final Map<String, String> TYPES = read();

    private HostContentTypes() {
    }

    /** The type for an extension in the table's own case, or null. */
    static String of(String extension) {
        return TYPES.get(extension);
    }

    private static Map<String, String> read() {
        List<String> rows;
        try {
            rows = Files.readAllLines(Path.of("/etc/mime.types"));
        } catch (IOException e) {
            return Map.of();
        }
        Map<String, String> types = new HashMap<>();
        for (String row : rows) {
            int comment = row.indexOf('#');
            StringTokenizer words = new StringTokenizer(comment < 0 ? row : row.substring(0, comment));
            if (words.hasMoreTokens()) {
                String type = words.nextToken().toLowerCase(Locale.ROOT);
                while (words.hasMoreTokens()) {
                    types.putIfAbsent(words.nextToken(), type);
                }
            }
        }
        return types;
    }
}
