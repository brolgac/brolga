import java.util.Locale;
import java.util.Scanner;

/**
 * A next that asks for what the last hasNext accepted returns it, although the delimiter has
 * changed, until a call searches for something else.
 */
public class ScannerRemembered {
    static String run(Scanner s, String call) {
        try {
            return String.valueOf(switch (call) {
                case "hasNext" -> s.hasNext();
                case "next" -> s.next();
                case "hasPattern" -> s.hasNext(".+");
                case "pattern" -> s.next(".+");
                case "hasLine" -> s.hasNextLine();
                case "line" -> s.nextLine();
                case "hasByte" -> s.hasNextByte();
                case "byte" -> s.nextByte();
                case "hasShort" -> s.hasNextShort();
                case "hasShort8" -> s.hasNextShort(8);
                case "hasShort16" -> s.hasNextShort(16);
                case "hasInt" -> s.hasNextInt();
                case "hasInt16" -> s.hasNextInt(16);
                case "int" -> s.nextInt();
                case "int16" -> s.nextInt(16);
                case "hasLong" -> s.hasNextLong();
                case "long" -> s.nextLong();
                case "hasBig" -> s.hasNextBigInteger();
                case "big" -> s.nextBigInteger();
                case "hasFloat" -> s.hasNextFloat();
                case "float" -> s.nextFloat();
                case "hasDouble" -> s.hasNextDouble();
                case "double" -> s.nextDouble();
                case "hasDecimal" -> s.hasNextBigDecimal();
                case "decimal" -> s.nextBigDecimal();
                case "hasBoolean" -> s.hasNextBoolean();
                case "boolean" -> s.nextBoolean();
                case "findNone" -> s.findInLine("zz");
                case "horizonNone" -> s.findWithinHorizon("zz", 0);
                case "skipNone" -> s.skip("z*") == s;
                case "delimiter" -> s.useDelimiter(";") == s;
                case "radix10" -> s.useRadix(10) == s;
                case "radix16" -> s.useRadix(16) == s;
                case "locale" -> s.useLocale(Locale.ROOT) == s;
                case "reset" -> s.reset() == s;
                case "match" -> s.match().group();
                default -> throw new AssertionError(call);
            });
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static void calls(String input, String calls) {
        Scanner s = new Scanner(input);
        StringBuilder b = new StringBuilder(input + ":");
        for (String call : calls.split(" ")) {
            b.append(' ').append(call).append('=').append(run(s, call));
        }
        b.append(" | match=").append(run(s, "match")).append(" rest=").append(run(s, "line"));
        System.out.println(b.toString().replace("\n", "\\n"));
    }

    public static void main(String[] args) {
        String text = "12 34;56";
        String[] has = {"hasByte", "hasShort", "hasInt", "hasLong", "hasBig", "hasFloat", "hasDouble", "hasDecimal"};
        String[] take = {"byte", "short", "int", "long", "big", "float", "double", "decimal"};
        for (int i = 0; i < has.length; i++) {
            if (!take[i].equals("short")) {
                calls(text, has[i] + " delimiter " + take[i]);
                calls(text, has[i] + " delimiter hasNext " + take[i]);
            }
        }
        for (String between : new String[] {"findNone", "horizonNone", "skipNone", "radix10", "radix16",
                "locale", "reset", "match", "long", "boolean", "int16", "hasLong", "hasByte", "hasDouble",
                "hasDecimal", "hasBig", "hasShort", "hasShort8", "hasShort16", "hasPattern", "hasBoolean",
                "hasLine", "next", "pattern", "int", "line"}) {
            calls(text, "hasInt delimiter " + between + " int");
        }
        calls(text, "hasInt delimiter hasShort8 hasShort int");
        calls(text, "hasInt delimiter hasShort16 int16");
        calls(text, "hasInt16 delimiter int16");
        calls(text, "hasInt16 delimiter int");
        calls(text, "hasInt16 delimiter hasShort int");
        calls(text, "hasInt delimiter radix16 int");
        calls(text, "hasInt delimiter radix16 radix10 int");
        calls(text, "radix16 hasInt delimiter hasDecimal int");
        calls(text, "radix16 hasDouble delimiter hasDecimal double");
        calls(text, "hasBig delimiter hasShort8 big");
        calls(text, "hasDouble delimiter hasShort8 double");
        calls("1999 x", "hasInt hasByte int");
        calls("12 34", "hasInt int int");
        for (String between : new String[] {"delimiter", "delimiter hasNext", "delimiter radix16",
                "delimiter hasInt", "delimiter findNone", "delimiter long", "reset delimiter"}) {
            calls(text, "hasPattern " + between + " pattern");
        }
        for (String between : new String[] {"", "hasNext ", "hasPattern ", "hasInt ", "findNone ", "delimiter "}) {
            calls(text, "hasLine " + between + "line");
        }
        calls("true 12", "hasBoolean hasNext boolean");
        calls(text, "next hasInt hasNext int");
        calls(text, "next hasDouble hasNext double");
    }
}
