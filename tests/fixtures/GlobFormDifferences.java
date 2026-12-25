import java.nio.file.FileSystems;
import java.nio.file.Path;

/** Globs and regular expressions that treat the Unicode forms of a name as the JVM on macOS doesn't. */
public class GlobFormDifferences {
    static void print(String what, String pattern, String name) {
        System.out.println(what + ": " + FileSystems.getDefault().getPathMatcher(pattern).matches(Path.of(name)));
    }

    public static void main(String[] args) {
        print("a letter and a star match the letter with an accent", "glob:fe*", "fe\u0301");
        print("an omega matches the ohm sign", "glob:\u03a9", "\u2126");
        print("two question marks match three jamo", "glob:??", "\u1112\u1161\u11ab");
        print("two question marks match two marks that do not compose", "glob:??", "\u0344");
        print("a regular expression matches the other form", "regex:f\u00e9", "fe\u0301");
        // The Kelvin sign composes to K, which stands before the a.
        print("a range up to the Kelvin sign matches a letter", "glob:[a-\u212a]", "b");
    }
}
