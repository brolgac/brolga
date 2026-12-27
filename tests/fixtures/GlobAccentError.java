import java.nio.file.FileSystems;
import java.util.regex.PatternSyntaxException;

/** What the exception of a glob with an accented letter says of the pattern. */
public class GlobAccentError {
    public static void main(String[] args) {
        try {
            FileSystems.getDefault().getPathMatcher("glob:aZ09 \u00e9[A-\\]");
            System.out.println("no exception");
        } catch (PatternSyntaxException e) {
            System.out.println(e.getPattern() + " " + e.getIndex() + " " + e.getDescription());
        }
    }
}
