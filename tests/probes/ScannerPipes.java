import java.util.Scanner;

/**
 * How much input each search call waits for. Run with one call per run, such as {@code inLine b},
 * on a pipe, send the input in pieces and note after which piece the result line appears.
 */
public class ScannerPipes {
    public static void main(String[] args) {
        Scanner s = new Scanner(System.in);
        String pattern = args.length > 1 ? args[1] : "";
        String result;
        try {
            result = switch (args[0]) {
                case "inLine" -> s.findInLine(pattern);
                case "horizon" -> s.findWithinHorizon(pattern, Integer.parseInt(args[2]));
                case "skip" -> {
                    s.skip(pattern);
                    yield s.match().group();
                }
                case "findAll" -> s.findAll(pattern).findFirst().map(m -> m.group()).orElse(null);
                case "tokens" -> s.tokens().findFirst().orElse(null);
                case "hasNext" -> String.valueOf(s.hasNext(pattern));
                case "nextBigInteger" -> String.valueOf(s.nextBigInteger());
                case "nextBigDecimal" -> String.valueOf(s.nextBigDecimal());
                case "lineThenInLine" -> {
                    s.nextLine();
                    yield s.findInLine(pattern);
                }
                default -> throw new IllegalArgumentException(args[0]);
            };
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println("result " + (result == null ? "null" : "'" + result.replace("\n", "\\n") + "'"));
    }
}
