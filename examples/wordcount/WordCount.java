import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Counts words in the files named as arguments, or on standard input when there are none. */
public class WordCount {
    public static void main(String[] args) throws IOException {
        List<String> lines = new ArrayList<>();
        if (args.length == 0) {
            var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                lines.add(line);
            }
        } else {
            for (String name : args) {
                lines.addAll(Files.readAllLines(Path.of(name)));
            }
        }

        Map<String, Integer> counts = new TreeMap<>();
        int total = 0;
        for (String line : lines) {
            for (String word : line.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}']+")) {
                if (!word.isEmpty()) {
                    counts.merge(word, 1, Integer::sum);
                    total++;
                }
            }
        }

        System.out.println(lines.size() + " lines, " + total + " words, " + counts.size() + " distinct");
        counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(10)
                .forEach(e -> System.out.printf("%5d  %s%n", e.getValue(), e.getKey()));

        Path vocabulary = Path.of("vocabulary.txt");
        Files.write(vocabulary, counts.keySet());
        System.out.println(vocabulary + ": " + Files.size(vocabulary) + " bytes");
    }
}
