import java.util.Locale;

/**
 * Case mapping of short ASCII words and of text that needs the full tables, through the
 * no-argument forms and the Locale forms. The arguments are the repetition count and optionally
 * "no-argument" or "locale" to run one form only. Prints a checksum only, so builds can be
 * compared with hyperfine.
 */
public class CaseMappingBench {
    public static void main(String[] args) {
        int repetitions = Integer.parseInt(args[0]);
        String[] words = {"title", "Configuration", "HTTP-Header", "x", "the quick brown fox jumps over the lazy dog",
            "stra\u00DFe \u00C5ngstr\u00F6m", "\u03A3\u03A4\u0391\u03A3\u0399\u03A3", "ID", "iI\u0130\u0131"};
        boolean noArgument = args.length < 2 || args[1].equals("no-argument");
        boolean withLocale = args.length < 2 || args[1].equals("locale");
        long checksum = 0;
        for (int r = 0; r < repetitions; r++) {
            for (String word : words) {
                if (noArgument) {
                    checksum += word.toUpperCase().length() * 31L + word.toLowerCase().hashCode();
                }
                if (withLocale) {
                    checksum += word.toUpperCase(Locale.ROOT).hashCode() + word.toLowerCase(Locale.ENGLISH).length();
                }
            }
        }
        System.out.println(checksum);
    }
}
