import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.Random;

public class GlobRandom412 {
    public static void main(String[] args) {
        Random random = new Random(412);
        String alphabet = "ab1d*?[]{},\\!^-.&|()$+#/ \n\u00e9";
        String[] names = {"", "a", "d", "1", "a/b", "a\nb", "\u0007", "a.b", ".a"};
        String[] fixed = {"\\d", "\\a", "\\b", "\\1", "\\*", "[]", "[]]", ",-[]]",
                "[z-a", "[a/", "[z-a]", "[a-]"};
        for (int i = 0; i < fixed.length + 400; i++) {
            String glob;
            if (i < fixed.length) {
                glob = fixed[i];
            } else {
                StringBuilder generated = new StringBuilder();
                for (int n = 1 + random.nextInt(6); n > 0; n--) {
                    generated.append(alphabet.charAt(random.nextInt(alphabet.length())));
                }
                glob = generated.toString();
            }
            StringBuilder line = new StringBuilder(i + " " + glob.replace("\n", "<nl>") + " ");
            try {
                PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
                for (String name : names) {
                    line.append(matcher.matches(Path.of(name)) ? '1' : '0');
                }
            } catch (Exception e) {
                line.append(e.getClass().getSimpleName()).append(": ")
                        .append(e.getMessage().replace("\n", "|"));
            }
            System.out.println(line);
        }
    }
}
