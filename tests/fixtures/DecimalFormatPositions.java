import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Currency;
import java.util.Locale;

/** Where a number parse ends, and the index it reports when it fails. */
public class DecimalFormatPositions {
    static final String[] PATTERNS = {"0.00", "#,##0.##", "#,##0%", "0.00 \u00a4", "\u00a40.00", "\u00a4#,##0.00;(\u00a4#,##0.00)", "'ab'0'cd'",
            "0;'neg'0", "0'x';0'y'", "'a'0;'ab'0", "#,##0.0E0", "+0;-0", "0;(0)", "#,##0' ,'", "#,##0','"};
    static final String[] PREFIXES = {"", "-", "+", "ab", "a", "neg", "(", "$", "-$", "US", "--", " "};
    static final String[] NUMBERS = {"", "x", "1", "1.2", ".", ",", "-", "1,", "1,,", "1,,2", "1,x", "1,.5", "1,.", "1.,5", ",1", ",,1", ",x",
            "1,234,", "1,E5", "1E5,", "1 2", "1.2.3", "1.5,6", "1E", "1E-", "1E5.5", "E2", "..", "\u221e", "\u221ex", "NaN", "NaNx", ",.", ".x", "\u0663", "0,", "150", "1.E5", "1E-1",
            "1E400", "9223372036854775808", "0E5", ",.5"};
    static final String[] SUFFIXES = {"", "cd", "%", " $", ")", ",", " ,", "x"};

    static String outcome(NumberFormat format, String text, int start) {
        ParsePosition position = new ParsePosition(start);
        Number number = format.parse(text, position);
        return (number instanceof Long ? "" : "~") + number + " " + position.getIndex() + "/" + position.getErrorIndex();
    }

    /** A value over a multiplier: whole ones are longs, and a BigDecimal keeps its scale. */
    static void multipliers() {
        String[] numbers = {"0", "1", "250", "1.5", "0.004", "0.0040", "0.10", "1E-400", "1E20", "1E21", "922337203685477580700",
                "922337203685477590000", "9223372036854775807", "9007199254740993", "33333333333333333333", "300.0", "\u221e", "7.000", "0.05E3"};
        for (int by : new int[] {100, 2, 3, -1, -100, 0, 7, Integer.MIN_VALUE}) {
            for (int mode = 0; mode < 4; mode++) {
                DecimalFormat format = new DecimalFormat("0.###", new DecimalFormatSymbols(Locale.US));
                format.setMultiplier(by);
                format.setParseIntegerOnly((mode & 1) != 0);
                format.setParseBigDecimal((mode & 2) != 0);
                format.setRoundingMode(by == 7 ? RoundingMode.CEILING : RoundingMode.HALF_EVEN);
                StringBuilder line = new StringBuilder(by + " " + mode);
                for (String number : numbers) {
                    for (String sign : new String[] {"", "-"}) {
                        String result;
                        try {
                            result = outcome(format, sign + number, 0);
                        } catch (ArithmeticException e) {
                            result = e.getMessage();
                        }
                        line.append(" | ").append(result);
                    }
                }
                System.out.println(line);
            }
        }
    }

    public static void main(String[] args) {
        for (String pattern : PATTERNS) {
            for (int mode = 0; mode < 4; mode++) {
                DecimalFormat format = new DecimalFormat(pattern, new DecimalFormatSymbols(Locale.US));
                format.setParseIntegerOnly((mode & 1) != 0);
                if ((mode & 2) != 0) {
                    format.setGroupingUsed(!format.isGroupingUsed());
                }
                for (String prefix : PREFIXES) {
                    StringBuilder line = new StringBuilder(pattern + " " + mode + " [" + prefix + "]");
                    for (String number : NUMBERS) {
                        line.append(" |");
                        for (String suffix : SUFFIXES) {
                            String text = prefix + number + suffix;
                            String here = outcome(format, text, 0);
                            line.append(' ').append(here);
                            ParsePosition later = new ParsePosition(2);
                            Number again = format.parse("zz" + text, later);
                            String moved = (again instanceof Long ? "" : "~") + again + " " + (later.getIndex() - 2) + "/"
                                    + (later.getErrorIndex() < 0 ? -1 : later.getErrorIndex() - 2);
                            if (!moved.equals(here)) {
                                line.append(" but later ").append(moved);
                            }
                        }
                    }
                    System.out.println(line);
                }
            }
        }
        multipliers();
        for (String tag : new String[] {"en-US", "en-Latn-US", "und", "en-Dsrt-US"}) {
            NumberFormat format = NumberFormat.getCurrencyInstance(Locale.forLanguageTag(tag));
            format.setCurrency(Currency.getInstance("USD"));
            String text = format.format(0).replace('0', 'x');
            System.out.println(tag + " " + text + " " + outcome(format, text, 0));
        }
    }
}
