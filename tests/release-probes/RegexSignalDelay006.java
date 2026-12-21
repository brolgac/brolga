import java.util.regex.Pattern;

/** A bounded backtracking call on a String, with a hook that marks signal delivery. */
public class RegexSignalDelay006 {
    public static void main(String[] args) {
        String input = "a".repeat(26);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook ran")));
        System.out.println("ready");
        boolean matched = Pattern.compile("(a+)+b").matcher(input).matches();
        System.out.println("match finished " + matched);
    }
}
