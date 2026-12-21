package java.text;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Decimal number formatting and parsing from a pattern. The pattern rules, the rounding of doubles
 * and the messages follow the JDK documentation and probes on OpenJDK 25.
 *
 * <p>A double is shown with the digits described at {@code Decimal.of(double)} when they fit. When
 * they do not, the exact binary value is rounded with the rounding mode, so 1.005 rounds down
 * under HALF_UP.
 *
 * <p>Strict parsing (isStrict and setStrict) is not provided.
 */
public class DecimalFormat extends NumberFormat {
    private static final int LIMITED_INTEGER_PLACES = 309;
    private static final int LIMITED_FRACTION_PLACES = 340;
    private static final String UNNECESSARY_MESSAGE =
            "Rounding needed with the rounding mode being set to RoundingMode.UNNECESSARY";

    private DecimalFormatSymbols symbols;
    private Affix positivePrefix;
    private Affix positiveSuffix;
    private Affix negativePrefix;
    private Affix negativeSuffix;
    private int multiplier = 1;
    private int groupingSize;
    private boolean decimalSeparatorAlwaysShown;
    private boolean parseBigDecimal;
    private boolean useExponent;
    private int exponentWidth;

    public DecimalFormat() {
        this("#,##0.###", DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT)));
    }

    public DecimalFormat(String pattern) {
        this(pattern, DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT)));
    }

    // The constructor applies the pattern through applyPattern, which a subclass could override.
    @SuppressWarnings("this-escape")
    public DecimalFormat(String pattern, DecimalFormatSymbols symbols) {
        this.symbols = (DecimalFormatSymbols) symbols.clone();
        applyPattern(pattern);
    }

    /**
     * A prefix or suffix: either pattern text or literal text. Pattern text is kept in an unambiguous
     * form, unlike pattern syntax. An apostrophe followed by any character is that character as a
     * literal, and {@code '%}, {@code '‰}, {@code '-} and {@code '¤} are literal specials. An apostrophe
     * followed by {@link #BREAK} separates two currency signs that pattern syntax would join. Every
     * other character is itself, with {@code %}, {@code ‰}, {@code -} and {@code ¤} acting as specials.
     */
    private record Affix(String pattern, String literal) {
        /** Separates two single currency signs, which a suffix gets when it resumes the number between them. */
        static final char BREAK = '\uFFFF';

        static Affix ofPattern(String pattern) {
            return new Affix(pattern, null);
        }

        static Affix ofLiteral(String text) {
            return new Affix(null, Objects.requireNonNull(text));
        }

        String expand(DecimalFormatSymbols symbols) {
            StringBuilder text = new StringBuilder();
            append(text, symbols, null, 0);
            return text.toString();
        }

        /** Appends the expanded text, reporting the spans of special characters to `fields`. */
        void append(StringBuilder out, DecimalFormatSymbols symbols, Fields fields, int base) {
            if (literal != null) {
                out.append(literal);
                return;
            }
            for (int i = 0; i < pattern.length(); i++) {
                char c = pattern.charAt(i);
                if (c == '\'') {
                    char escaped = pattern.charAt(++i);
                    if (escaped != BREAK) {
                        out.append(escaped);
                    }
                    continue;
                }
                int start = out.length();
                NumberFormat.Field field = null;
                switch (c) {
                    case '%' -> {
                        out.append(symbols.getPercent());
                        field = NumberFormat.Field.PERCENT;
                    }
                    case '‰' -> {
                        out.append(symbols.getPerMill());
                        field = NumberFormat.Field.PERMILLE;
                    }
                    case '-' -> {
                        out.append(symbols.getMinusSign());
                        field = NumberFormat.Field.SIGN;
                    }
                    case '¤' -> {
                        if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '¤') {
                            out.append(symbols.getInternationalCurrencySymbol());
                            i++;
                        } else {
                            out.append(symbols.getCurrencySymbol());
                        }
                        field = NumberFormat.Field.CURRENCY;
                    }
                    default -> out.append(c);
                }
                if (field != null && fields != null) {
                    fields.add(field, base + start, base + out.length());
                }
            }
        }

        boolean contains(char special) {
            if (literal != null) {
                return false;
            }
            for (int i = 0; i < pattern.length(); i++) {
                char c = pattern.charAt(i);
                if (c == '\'') {
                    i++;
                } else if (c == special) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The text this affix takes in a pattern, with the special characters localized when asked.
         * Like the JDK, it splits literal text at specials and apostrophes, quotes each run that holds a
         * special character as a whole, and writes apostrophes outside the quotes.
         */
        String toPattern(DecimalFormatSymbols symbols, boolean localized) {
            if (literal != null) {
                boolean special = false;
                for (int i = 0; i < literal.length(); i++) {
                    special |= AFFIX_SPECIALS.indexOf(literal.charAt(i)) >= 0;
                }
                return special ? "'" + literal.replace("'", "''") + "'" : literal;
            }
            StringBuilder text = new StringBuilder();
            StringBuilder run = new StringBuilder();
            for (int i = 0; i < pattern.length(); i++) {
                char c = pattern.charAt(i);
                if (c == '\'') {
                    char escaped = pattern.charAt(++i);
                    if (escaped == '\'') {
                        flushRun(text, run);
                        text.append("''");
                    } else if (escaped != BREAK) {
                        run.append(escaped);
                    }
                    continue;
                }
                if (c == '%' || c == '‰' || c == '-' || c == '¤') {
                    flushRun(text, run);
                    text.append(!localized ? c : switch (c) {
                        case '%' -> symbols.getPercent();
                        case '‰' -> symbols.getPerMill();
                        case '-' -> symbols.getMinusSign();
                        default -> c;
                    });
                } else {
                    run.append(c);
                }
            }
            flushRun(text, run);
            return text.toString();
        }

        private static void flushRun(StringBuilder text, StringBuilder run) {
            boolean special = false;
            for (int i = 0; i < run.length(); i++) {
                special |= AFFIX_SPECIALS.indexOf(run.charAt(i)) >= 0;
            }
            if (special) {
                text.append('\'').append(run).append('\'');
            } else {
                text.append(run);
            }
            run.setLength(0);
        }
    }

    /** Characters that a literal affix must quote in a pattern. */
    private static final String AFFIX_SPECIALS = "0#,.;%‰¤'-";

    // ---- Patterns ----

    public void applyPattern(String pattern) {
        new PatternReader(pattern).read();
    }

    public void applyLocalizedPattern(String pattern) {
        String standard = "#0,.;%‰-E";
        String local = new String(new char[] {symbols.getDigit(), symbols.getZeroDigit(),
            symbols.getGroupingSeparator(), symbols.getDecimalSeparator(), symbols.getPatternSeparator(),
            symbols.getPercent(), symbols.getPerMill(), symbols.getMinusSign(),
            symbols.getExponentSeparator().charAt(0)});
        StringBuilder translated = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            int index = local.indexOf(c);
            if (c == '\'') {
                quoted = !quoted;
                translated.append(c);
            } else if (quoted) {
                translated.append(c);
            } else if (index >= 0) {
                translated.append(standard.charAt(index));
            } else if (standard.indexOf(c) >= 0) {
                translated.append('\'').append(c).append('\'');
            } else {
                translated.append(c);
            }
        }
        applyPattern(translated.toString());
    }

    /** Reads one pattern into this format's settings. */
    private final class PatternReader {
        private final String pattern;
        private int i;
        private int multiplierFound = 1;
        private boolean negativePart;
        /** Percent and per-mille signs seen in the current subpattern. */
        private int percents;
        /** Where the positive suffix's run of 'E's after the exponent digits starts, and its length. */
        private int exponentRunStart;
        private int exponentRunLength;

        PatternReader(String pattern) {
            this.pattern = pattern;
        }

        void read() {
            if (pattern.isEmpty()) {
                readEmpty();
                return;
            }
            Affix prefix = readAffix(null);
            NumberPart number = new NumberPart();
            readNumber(number);
            Affix suffix = readAffix(number);
            // A suffix can go back to the number, so the last grouping digits are known only now.
            if (number.grouped && number.groupDigits == 0) {
                throw malformed("Malformed pattern");
            }
            Affix negPrefix = null;
            Affix negSuffix = null;
            if (i < pattern.length()) {
                i++;
                negativePart = true;
                percents = 0;
                if (i < pattern.length()) {
                    // The JDK takes only the affixes from a negative subpattern and skips its number unread.
                    negPrefix = readAffix(null);
                    skipNegativeNumber();
                    negSuffix = readAffix(number);
                    if (i < pattern.length()) {
                        throw new IllegalArgumentException("Unquoted special character '" + pattern.charAt(i)
                                + "' in pattern \"" + pattern + "\"");
                    }
                }
            }

            // A negative subpattern with the positive affixes is dropped, as if it were absent.
            if (negPrefix != null && negPrefix.pattern().equals(prefix.pattern())
                    && negSuffix.pattern().equals(suffix.pattern())) {
                negPrefix = null;
                negSuffix = null;
            }
            positivePrefix = prefix;
            positiveSuffix = suffix;
            if (negPrefix != null) {
                negativePrefix = negPrefix;
                negativeSuffix = negSuffix;
            } else if (exponentRunLength > 0) {
                // Unquoted 'E's right after the exponent digits belong to the suffix. The JDK leaves them
                // out of the derived negative suffix, and the derived negative prefix gets no minus sign.
                String text = suffix.pattern();
                negativePrefix = prefix;
                negativeSuffix = Affix.ofPattern(text.substring(0, exponentRunStart)
                        + text.substring(exponentRunStart + exponentRunLength));
            } else {
                negativePrefix = Affix.ofPattern("-" + prefix.pattern());
                negativeSuffix = suffix;
            }
            multiplier = multiplierFound;
            number.apply();
        }

        /** Records the run of unquoted 'E's at the reading position when it follows exponent digits. */
        private void noteExponentRun(NumberPart number, int at) {
            int end = i;
            while (number.exponentDigits > 0 && end < pattern.length() && pattern.charAt(end) == 'E') {
                end++;
            }
            if (end > i) {
                exponentRunStart = at;
                exponentRunLength = end - i;
            }
        }

        private void skipNegativeNumber() {
            while (i < pattern.length() && "#0,.E".indexOf(pattern.charAt(i)) >= 0) {
                i++;
            }
        }

        private void readEmpty() {
            positivePrefix = Affix.ofPattern("");
            positiveSuffix = Affix.ofPattern("");
            negativePrefix = Affix.ofPattern("-");
            negativeSuffix = Affix.ofPattern("");
            multiplier = 1;
            useExponent = false;
            decimalSeparatorAlwaysShown = false;
            groupingSize = 3;
            setGroupingUsed(true);
            setMaximumIntegerDigits(Integer.MAX_VALUE);
            setMinimumIntegerDigits(0);
            setMaximumFractionDigits(LIMITED_FRACTION_PLACES);
            setMinimumFractionDigits(0);
        }

        private IllegalArgumentException malformed(String what) {
            return new IllegalArgumentException(what + " \"" + pattern + "\"");
        }

        /**
         * Reads a prefix (up to the number part) when {@code number} is null, or a suffix (up to the
         * pattern separator). An unquoted digit, grouping or decimal character in a suffix goes on
         * reading the number part, as the JDK does.
         */
        private Affix readAffix(NumberPart number) {
            boolean prefix = number == null;
            StringBuilder text = new StringBuilder();
            boolean quoted = false;
            // An unquoted currency sign was the last thing read, and whether the number resumed since.
            boolean afterCurrency = false;
            boolean resumedSinceCurrency = false;
            if (!prefix && !negativePart) {
                noteExponentRun(number, 0);
            }
            while (i < pattern.length()) {
                char c = pattern.charAt(i);
                if (c == '\'') {
                    if (i + 1 < pattern.length() && pattern.charAt(i + 1) == '\'') {
                        appendLiteral(text, '\'');
                        afterCurrency = false;
                        i += 2;
                        continue;
                    }
                    quoted = !quoted;
                    i++;
                    continue;
                }
                if (quoted) {
                    // The JDK joins a quoted currency sign to an unquoted one just before it.
                    if (c == '¤' && afterCurrency) {
                        text.append(c);
                    } else {
                        appendLiteral(text, c);
                    }
                    afterCurrency = false;
                    i++;
                    continue;
                }
                if (prefix && (c == '#' || c == '0' || c == ',' || c == '.')) {
                    break;
                }
                if (c == ';') {
                    if (prefix) {
                        throw malformed("Unquoted special character ';' in pattern");
                    }
                    break;
                }
                if (!prefix && (c == '#' || c == '0' || c == ',' || c == '.')) {
                    if (negativePart) {
                        skipNegativeNumber();
                    } else {
                        readNumber(number);
                        noteExponentRun(number, text.length());
                    }
                    resumedSinceCurrency = true;
                    continue;
                }
                if (c == '%' || c == '‰') {
                    if (percents++ > 0) {
                        throw malformed("Too many percent/per mille characters in pattern");
                    }
                    if (!negativePart) {
                        multiplierFound = c == '%' ? 100 : 1000;
                    }
                }
                if (c == '¤') {
                    if (afterCurrency && resumedSinceCurrency) {
                        text.append('\'').append(Affix.BREAK);
                    }
                    // A second adjacent sign forms the international symbol and ends the pair.
                    afterCurrency = !afterCurrency || resumedSinceCurrency;
                    resumedSinceCurrency = false;
                } else {
                    afterCurrency = false;
                }
                text.append(c);
                i++;
            }
            if (quoted) {
                throw malformed("Malformed pattern");
            }
            return Affix.ofPattern(text.toString());
        }

        /** Appends a character as a literal: special characters and apostrophes take an apostrophe first. */
        private static void appendLiteral(StringBuilder text, char c) {
            if (AFFIX_SPECIALS.indexOf(c) >= 0) {
                text.append('\'');
            }
            text.append(c);
        }

        /** Reads number characters into {@code part}, at the start or when a suffix goes back to the number. */
        private void readNumber(NumberPart part) {
            // A second 'E' ends an exponent read by this call, but an exponent read before the suffix
            // cannot be followed by another one.
            boolean hadExponent = part.exponentDigits > 0;
            while (i < pattern.length()) {
                char c = pattern.charAt(i);
                if (c == '#') {
                    if (part.decimal) {
                        part.fractionOptional++;
                    } else {
                        if (part.integerZeros > 0) {
                            throw malformed("Malformed pattern");
                        }
                        part.integerOptional++;
                        part.groupDigits++;
                    }
                } else if (c == '0') {
                    if (part.decimal) {
                        if (part.fractionOptional > 0) {
                            throw malformed("Unexpected '0' in pattern");
                        }
                        part.fractionZeros++;
                    } else {
                        part.integerZeros++;
                        part.groupDigits++;
                    }
                } else if (c == ',') {
                    if (part.decimal) {
                        throw malformed("Malformed pattern");
                    }
                    part.grouped = true;
                    part.groupDigits = 0;
                } else if (c == '.') {
                    if (part.decimal) {
                        throw malformed("Multiple decimal separators in pattern");
                    }
                    part.decimal = true;
                } else if (c == 'E') {
                    if (part.exponentDigits > 0) {
                        if (hadExponent) {
                            throw malformed("Multiple exponential symbols in pattern");
                        }
                        break;
                    }
                    int start = ++i;
                    while (i < pattern.length() && pattern.charAt(i) == '0') {
                        i++;
                    }
                    part.exponentDigits = i - start;
                    if (part.exponentDigits == 0) {
                        throw malformed("Malformed exponential pattern");
                    }
                    continue;
                } else {
                    break;
                }
                i++;
            }
        }
    }

    /** The digit counts of a pattern's number part. */
    private final class NumberPart {
        int integerOptional;
        int integerZeros;
        int fractionZeros;
        int fractionOptional;
        int groupDigits;
        int exponentDigits;
        boolean grouped;
        boolean decimal;

        void apply() {
            int integerDigits = integerOptional + integerZeros;
            int fractionDigits = fractionZeros + fractionOptional;
            decimalSeparatorAlwaysShown = decimal && (integerDigits == 0 || fractionDigits == 0);
            int minInteger = integerZeros;
            int minFraction = fractionZeros;
            if (integerZeros == 0 && fractionZeros == 0 && decimal) {
                if (integerOptional > 0) {
                    minInteger = 1;
                } else if (fractionOptional > 0) {
                    minFraction = 1;
                }
            }
            useExponent = exponentDigits > 0;
            exponentWidth = exponentDigits;
            groupingSize = grouped ? groupDigits : 0;
            setGroupingUsed(grouped);
            setMaximumIntegerDigits(useExponent ? integerDigits : Integer.MAX_VALUE);
            setMinimumIntegerDigits(minInteger);
            setMaximumFractionDigits(fractionDigits);
            setMinimumFractionDigits(minFraction);
        }
    }

    public String toPattern() {
        return pattern(false);
    }

    public String toLocalizedPattern() {
        return pattern(true);
    }

    private String pattern(boolean localized) {
        char digit = localized ? symbols.getDigit() : '#';
        char zero = localized ? symbols.getZeroDigit() : '0';
        char group = localized ? symbols.getGroupingSeparator() : ',';
        StringBuilder number = new StringBuilder();
        int minInteger = getMinimumIntegerDigits();
        boolean grouped = isGroupingUsed() && groupingSize > 0;
        int count;
        if (useExponent) {
            count = getMaximumIntegerDigits();
        } else {
            count = grouped ? Math.max(groupingSize, minInteger) + 1 : minInteger + 1;
        }
        for (int position = count; position > 0; position--) {
            number.append(position <= minInteger ? zero : digit);
            if (grouped && position > 1 && (position - 1) % groupingSize == 0) {
                number.append(group);
            }
        }
        int maxFraction = getMaximumFractionDigits();
        if (maxFraction > 0 || decimalSeparatorAlwaysShown) {
            number.append(localized ? symbols.getDecimalSeparator() : '.');
            for (int n = 0; n < maxFraction; n++) {
                number.append(n < getMinimumFractionDigits() ? zero : digit);
            }
        }
        if (useExponent) {
            number.append(localized ? symbols.getExponentSeparator() : "E");
            for (int n = 0; n < exponentWidth; n++) {
                number.append(zero);
            }
        }
        StringBuilder text = new StringBuilder();
        text.append(positivePrefix.toPattern(symbols, localized)).append(number)
                .append(positiveSuffix.toPattern(symbols, localized));
        String defaultNegative = symbols.getMinusSign() + positivePrefix.expand(symbols);
        if (!negativePrefix.expand(symbols).equals(defaultNegative)
                || !negativeSuffix.expand(symbols).equals(positiveSuffix.expand(symbols))) {
            text.append(localized ? symbols.getPatternSeparator() : ';')
                    .append(negativePrefix.toPattern(symbols, localized)).append(number)
                    .append(negativeSuffix.toPattern(symbols, localized));
        }
        return text.toString();
    }

    // ---- Settings ----

    public DecimalFormatSymbols getDecimalFormatSymbols() {
        return (DecimalFormatSymbols) symbols.clone();
    }

    public void setDecimalFormatSymbols(DecimalFormatSymbols newSymbols) {
        symbols = (DecimalFormatSymbols) newSymbols.clone();
    }

    public String getPositivePrefix() {
        return positivePrefix.expand(symbols);
    }

    public void setPositivePrefix(String newValue) {
        positivePrefix = Affix.ofLiteral(newValue);
    }

    public String getNegativePrefix() {
        return negativePrefix.expand(symbols);
    }

    public void setNegativePrefix(String newValue) {
        negativePrefix = Affix.ofLiteral(newValue);
    }

    public String getPositiveSuffix() {
        return positiveSuffix.expand(symbols);
    }

    public void setPositiveSuffix(String newValue) {
        positiveSuffix = Affix.ofLiteral(newValue);
    }

    public String getNegativeSuffix() {
        return negativeSuffix.expand(symbols);
    }

    public void setNegativeSuffix(String newValue) {
        negativeSuffix = Affix.ofLiteral(newValue);
    }

    public int getMultiplier() {
        return multiplier;
    }

    public void setMultiplier(int newValue) {
        multiplier = newValue;
    }

    public int getGroupingSize() {
        return groupingSize;
    }

    public void setGroupingSize(int newValue) {
        if (newValue < 0 || newValue > 127) {
            throw new IllegalArgumentException("newValue is out of valid range. value: " + newValue);
        }
        groupingSize = newValue;
    }

    public boolean isDecimalSeparatorAlwaysShown() {
        return decimalSeparatorAlwaysShown;
    }

    public void setDecimalSeparatorAlwaysShown(boolean newValue) {
        decimalSeparatorAlwaysShown = newValue;
    }

    public boolean isParseBigDecimal() {
        return parseBigDecimal;
    }

    public void setParseBigDecimal(boolean newValue) {
        parseBigDecimal = newValue;
    }

    @Override
    public Currency getCurrency() {
        return symbols.getCurrency();
    }

    @Override
    public void setCurrency(Currency currency) {
        if (!symbols.hasCurrency(currency)) {
            symbols.setCurrency(currency);
        }
    }

    @Override
    public Object clone() {
        DecimalFormat copy = (DecimalFormat) super.clone();
        copy.symbols = (DecimalFormatSymbols) symbols.clone();
        return copy;
    }

    @Override
    public boolean equals(Object obj) {
        if (!super.equals(obj) || !(obj instanceof DecimalFormat other)) {
            return false;
        }
        return positivePrefix.equals(other.positivePrefix) && positiveSuffix.equals(other.positiveSuffix)
                && negativePrefix.equals(other.negativePrefix) && negativeSuffix.equals(other.negativeSuffix)
                && multiplier == other.multiplier && groupingSize == other.groupingSize
                && decimalSeparatorAlwaysShown == other.decimalSeparatorAlwaysShown
                && parseBigDecimal == other.parseBigDecimal && useExponent == other.useExponent
                && exponentWidth == other.exponentWidth && symbols.equals(other.symbols);
    }

    @Override
    public int hashCode() {
        return super.hashCode() * 37 + getPositivePrefix().hashCode();
    }

    /** The JDK's layout, a line ending included. */
    @Override
    public String toString() {
        return "DecimalFormat [locale: \"" + symbols.getLocale().getDisplayName() + "\", pattern: \""
                + toPattern() + "\"]\n";
    }

    // ---- Formatting ----

    /** Spans of number fields in formatted text, in the order they were written. */
    private static final class Fields {
        final List<Format.Field> fields = new ArrayList<>();
        final List<int[]> spans = new ArrayList<>();

        void add(Format.Field field, int begin, int end) {
            fields.add(field);
            spans.add(new int[] {begin, end});
        }

        /** Sets the position to the first span it asks for. */
        void locate(FieldPosition position) {
            Format.Field wanted = position.getFieldAttribute();
            if (wanted == null) {
                wanted = switch (position.getField()) {
                    case INTEGER_FIELD -> NumberFormat.Field.INTEGER;
                    case FRACTION_FIELD -> NumberFormat.Field.FRACTION;
                    default -> null;
                };
            }
            for (int n = 0; n < fields.size(); n++) {
                if (fields.get(n) == wanted) {
                    position.setBeginIndex(spans.get(n)[0]);
                    position.setEndIndex(spans.get(n)[1]);
                    return;
                }
            }
        }
    }

    @Override
    public final StringBuffer format(Object number, StringBuffer toAppendTo, FieldPosition pos) {
        Fields fields = new Fields();
        String text = formatObject(number, fields, toAppendTo.length());
        fields.locate(pos);
        return toAppendTo.append(text);
    }

    private String formatObject(Object number, Fields fields, int base) {
        if (number instanceof Long || number instanceof Integer || number instanceof Short
                || number instanceof Byte) {
            return formatLong(((Number) number).longValue(), fields, base);
        } else if (number instanceof BigDecimal decimal) {
            BigDecimal product = decimal.multiply(BigDecimal.valueOf(multiplier));
            return formatExact(product.signum() < 0, product.abs(), false, fields, base);
        } else if (number instanceof BigInteger integer) {
            BigInteger product = integer.multiply(BigInteger.valueOf(multiplier));
            return formatExact(product.signum() < 0, new BigDecimal(product.abs()), false, fields, base);
        } else if (number instanceof Number other) {
            return formatDouble(other.doubleValue(), fields, base);
        }
        throw new IllegalArgumentException("Cannot format given Object as a Number");
    }

    @Override
    public StringBuffer format(double number, StringBuffer result, FieldPosition fieldPosition) {
        Fields fields = new Fields();
        String text = formatDouble(number, fields, result.length());
        fields.locate(fieldPosition);
        return result.append(text);
    }

    @Override
    public StringBuffer format(long number, StringBuffer result, FieldPosition fieldPosition) {
        Fields fields = new Fields();
        String text = formatLong(number, fields, result.length());
        fields.locate(fieldPosition);
        return result.append(text);
    }

    @Override
    public AttributedCharacterIterator formatToCharacterIterator(Object obj) {
        Fields fields = new Fields();
        AttributedString text = new AttributedString(formatObject(Objects.requireNonNull(obj), fields, 0));
        for (int n = 0; n < fields.fields.size(); n++) {
            int[] span = fields.spans.get(n);
            if (span[0] < span[1]) {
                text.addAttribute(fields.fields.get(n), fields.fields.get(n), span[0], span[1]);
            }
        }
        return text.getIterator();
    }

    private String formatLong(long number, Fields fields, int base) {
        BigInteger product = BigInteger.valueOf(number).multiply(BigInteger.valueOf(multiplier));
        return formatExact(product.signum() < 0, new BigDecimal(product.abs()), true, fields, base);
    }

    private String formatDouble(double number, Fields fields, int base) {
        if (Double.isNaN(number)) {
            return symbols.getNaN();
        }
        double product = number * multiplier;
        boolean negative = Double.doubleToRawLongBits(product) < 0;
        double magnitude = Math.abs(product);
        StringBuilder out = new StringBuilder();
        (negative ? negativePrefix : positivePrefix).append(out, symbols, fields, base);
        if (Double.isInfinite(magnitude)) {
            int start = out.length();
            out.append(symbols.getInfinity());
            fields.add(NumberFormat.Field.INTEGER, base + start, base + out.length());
        } else {
            Decimal shortest = Decimal.of(magnitude);
            appendNumber(out, shortest, () -> new BigDecimal(magnitude), negative, true, fields, base);
        }
        (negative ? negativeSuffix : positiveSuffix).append(out, symbols, fields, base);
        return out.toString();
    }

    /** Formats an exact magnitude; `limited` applies the digit limits the JDK uses for long and double. */
    private String formatExact(boolean negative, BigDecimal magnitude, boolean limited, Fields fields, int base) {
        StringBuilder out = new StringBuilder();
        (negative ? negativePrefix : positivePrefix).append(out, symbols, fields, base);
        appendNumber(out, Decimal.of(magnitude), () -> magnitude, negative, limited, fields, base);
        (negative ? negativeSuffix : positiveSuffix).append(out, symbols, fields, base);
        return out.toString();
    }

    /** The rounding mode that rounds a magnitude the way the configured mode rounds the signed value. */
    private RoundingMode magnitudeMode(boolean negative) {
        RoundingMode mode = getRoundingMode();
        if (negative && mode == RoundingMode.CEILING) {
            return RoundingMode.FLOOR;
        }
        if (negative && mode == RoundingMode.FLOOR) {
            return RoundingMode.CEILING;
        }
        return mode;
    }

    private interface ExactValue {
        BigDecimal get();
    }

    private void appendNumber(StringBuilder out, Decimal digits, ExactValue exact, boolean negative, boolean limited,
            Fields fields, int base) {
        RoundingMode mode = magnitudeMode(negative);
        int maxInteger = getMaximumIntegerDigits();
        int minInteger = getMinimumIntegerDigits();
        int maxFraction = getMaximumFractionDigits();
        int minFraction = getMinimumFractionDigits();
        if (limited) {
            maxInteger = Math.min(maxInteger, LIMITED_INTEGER_PLACES);
            minInteger = Math.min(minInteger, LIMITED_INTEGER_PLACES);
            maxFraction = Math.min(maxFraction, LIMITED_FRACTION_PLACES);
            minFraction = Math.min(minFraction, LIMITED_FRACTION_PLACES);
        }
        if (useExponent) {
            appendScientific(out, digits, exact, mode, maxInteger, minInteger, maxFraction, minFraction, fields, base);
        } else {
            appendFixed(out, digits.round(digits.point + maxFraction, exact, mode), maxInteger,
                    minInteger, minFraction, fields, base);
        }
    }

    private boolean monetary() {
        return positivePrefix.contains('¤') || positiveSuffix.contains('¤')
                || negativePrefix.contains('¤') || negativeSuffix.contains('¤');
    }

    private void appendFixed(StringBuilder out, Decimal digits, int maxInteger, int minInteger, int minFraction,
            Fields fields, int base) {
        char zero = symbols.getZeroDigit();
        boolean monetary = monetary();
        char groupSeparator = monetary ? symbols.getMonetaryGroupingSeparator() : symbols.getGroupingSeparator();
        int integerCount = Math.max(digits.point, 0);
        int shown = Math.min(integerCount, maxInteger);
        int width = Math.max(shown, minInteger);
        int fractionCount = Math.max(digits.digits.length() - digits.point, 0);
        if (fractionCount < minFraction) {
            fractionCount = minFraction;
        }
        if (width == 0 && fractionCount == 0) {
            width = 1;
        }
        boolean grouped = isGroupingUsed() && groupingSize > 0;
        int integerStart = out.length();
        for (int position = width; position > 0; position--) {
            out.append((char) (zero + digits.at(digits.point - position)));
            if (grouped && position > 1 && (position - 1) % groupingSize == 0) {
                int start = out.length();
                out.append(groupSeparator);
                fields.add(NumberFormat.Field.GROUPING_SEPARATOR, base + start, base + out.length());
            }
        }
        fields.add(NumberFormat.Field.INTEGER, base + integerStart, base + out.length());
        if (fractionCount > 0 || decimalSeparatorAlwaysShown) {
            int start = out.length();
            out.append(monetary ? symbols.getMonetaryDecimalSeparator() : symbols.getDecimalSeparator());
            fields.add(NumberFormat.Field.DECIMAL_SEPARATOR, base + start, base + out.length());
        }
        int fractionStart = out.length();
        for (int n = 0; n < fractionCount; n++) {
            out.append((char) (zero + digits.at(digits.point + n)));
        }
        fields.add(NumberFormat.Field.FRACTION, base + fractionStart, base + out.length());
    }

    private void appendScientific(StringBuilder out, Decimal digits, ExactValue exact, RoundingMode mode, int maxInteger,
            int minInteger, int maxFraction, int minFraction, Fields fields, int base) {
        char zero = symbols.getZeroDigit();
        boolean engineering = maxInteger > minInteger && maxInteger > 1;
        int integerCount;
        int exponent;
        Decimal shown;
        int fractionCount;
        if (digits.isZero()) {
            // Engineering notation shows zero as one integer digit, with fraction zeros up to the
            // pattern's minimum significant digits.
            shown = digits;
            integerCount = engineering ? 1 : minInteger;
            exponent = 0;
            fractionCount = engineering ? Math.max(minInteger + minFraction - 1, 0) : minFraction;
        } else {
            shown = digits.round(maxInteger + maxFraction, exact, mode);
            int scientific = shown.point - 1;
            if (engineering) {
                exponent = Math.floorDiv(scientific, maxInteger) * maxInteger;
                integerCount = scientific - exponent + 1;
            } else {
                integerCount = minInteger;
                exponent = scientific - integerCount + 1;
            }
            fractionCount = Math.max(shown.digits.length() - integerCount, minInteger + minFraction - integerCount);
            fractionCount = Math.max(fractionCount, 0);
        }
        int integerStart = out.length();
        for (int n = 0; n < integerCount; n++) {
            out.append((char) (zero + shown.at(n)));
        }
        fields.add(NumberFormat.Field.INTEGER, base + integerStart, base + out.length());
        if (fractionCount > 0 || decimalSeparatorAlwaysShown) {
            int start = out.length();
            out.append(symbols.getDecimalSeparator());
            fields.add(NumberFormat.Field.DECIMAL_SEPARATOR, base + start, base + out.length());
        }
        int fractionStart = out.length();
        for (int n = 0; n < fractionCount; n++) {
            out.append((char) (zero + shown.at(integerCount + n)));
        }
        fields.add(NumberFormat.Field.FRACTION, base + fractionStart, base + out.length());
        int start = out.length();
        out.append(symbols.getExponentSeparator());
        fields.add(NumberFormat.Field.EXPONENT_SYMBOL, base + start, base + out.length());
        if (exponent < 0) {
            start = out.length();
            out.append(symbols.getMinusSign());
            fields.add(NumberFormat.Field.EXPONENT_SIGN, base + start, base + out.length());
        }
        String power = Integer.toString(Math.abs(exponent));
        start = out.length();
        for (int n = power.length(); n < exponentWidth; n++) {
            out.append(zero);
        }
        for (int n = 0; n < power.length(); n++) {
            out.append((char) (zero + power.charAt(n) - '0'));
        }
        fields.add(NumberFormat.Field.EXPONENT, base + start, base + out.length());
    }

    /** A non-negative decimal 0.digits * 10^point with no leading or trailing zeros; zero has no digits. */
    private static final class Decimal {
        final String digits;
        final int point;

        Decimal(String digits, int point) {
            int start = 0;
            while (start < digits.length() && digits.charAt(start) == '0') {
                start++;
            }
            int end = digits.length();
            while (end > start && digits.charAt(end - 1) == '0') {
                end--;
            }
            this.digits = digits.substring(start, end);
            this.point = this.digits.isEmpty() ? 0 : point - start;
        }

        /**
         * The digits the JDK's DecimalFormat shows for a positive finite double. They differ from
         * Double.toString's, and these rules were found by comparing hundreds of thousands of
         * random doubles on OpenJDK 25:
         *
         * <ul>
         *   <li>An integer below 2^63 shows its exact digits, with the last k rounded half up, where
         *       k is (e - 52) / 3 - 1 for binary exponent e, and 0 when that is negative.
         *   <li>Any other value shows the shortest decimal of at least two digits that lies strictly
         *       inside its rounding interval, the closest such one when there are two. Double.toString
         *       also accepts a decimal on the interval's edge, which is why 1e23 shows as
         *       9.999999999999999E22 here.
         * </ul>
         *
         * <p>Two known differences remain: some subnormals below 1.6E-322, and about one double in a
         * hundred between 2^84 and 2^85, where the JDK's 17th digit is one lower.
         */
        static Decimal of(double value) {
            if (value == Math.rint(value) && value < 0x1p63) {
                long whole = (long) value;
                int dropped = Math.max(0, (Math.getExponent(value) - 52) / 3 - 1);
                String digits = Long.toString(whole);
                BigDecimal rounded = new BigDecimal(whole).round(
                        new MathContext(digits.length() - dropped, RoundingMode.HALF_UP));
                return of(rounded);
            }
            BigDecimal exact = new BigDecimal(value);
            BigDecimal two = BigDecimal.valueOf(2);
            BigDecimal high = exact.add(new BigDecimal(Math.ulp(value)).divide(two));
            BigDecimal low = exact.add(new BigDecimal(Math.nextDown(value))).divide(two);
            int start = Math.max(2, digitCount(Double.toString(value)));
            for (int n = start; ; n++) {
                BigDecimal below = exact.round(new MathContext(n, RoundingMode.FLOOR));
                BigDecimal above = exact.round(new MathContext(n, RoundingMode.CEILING));
                boolean belowInside = below.compareTo(low) > 0 && below.compareTo(high) < 0;
                boolean aboveInside = above.compareTo(low) > 0 && above.compareTo(high) < 0;
                if (belowInside && aboveInside) {
                    int order = exact.subtract(below).compareTo(above.subtract(exact));
                    boolean useBelow = order < 0 || (order == 0 && !below.unscaledValue().testBit(0));
                    return of(useBelow ? below : above);
                } else if (belowInside) {
                    return of(below);
                } else if (aboveInside) {
                    return of(above);
                }
            }
        }

        /** The number of significant digits in Double.toString's text. */
        private static int digitCount(String text) {
            int e = text.indexOf('E');
            String mantissa = (e < 0 ? text : text.substring(0, e)).replace(".", "");
            int start = 0;
            while (start < mantissa.length() - 1 && mantissa.charAt(start) == '0') {
                start++;
            }
            int end = mantissa.length();
            while (end > start + 1 && mantissa.charAt(end - 1) == '0') {
                end--;
            }
            return end - start;
        }

        static Decimal of(BigDecimal value) {
            String unscaled = value.unscaledValue().toString();
            return new Decimal(unscaled, unscaled.length() - value.scale());
        }

        boolean isZero() {
            return digits.isEmpty();
        }

        /** The digit value at an index into the digits, which is 0 outside them. */
        int at(int index) {
            return index >= 0 && index < digits.length() ? digits.charAt(index) - '0' : 0;
        }

        /**
         * Keeps the first `count` digits, rounding the exact value with the mode when more remain. A
         * value whose first digit lies two or more places past the last kept one becomes zero in
         * every mode, UNNECESSARY included, as on the JDK.
         */
        Decimal round(int count, ExactValue exact, RoundingMode mode) {
            if (count >= digits.length()) {
                return this;
            }
            if (count < 0) {
                return new Decimal("", 0);
            }
            if (mode == RoundingMode.UNNECESSARY) {
                throw new ArithmeticException(UNNECESSARY_MESSAGE);
            }
            BigDecimal rounded = exact.get().setScale(count - point, mode);
            return of(rounded);
        }
    }

    // ---- Parsing ----

    @Override
    public Number parse(String text, ParsePosition pos) {
        int start = pos.getIndex();
        if (text.startsWith(symbols.getNaN(), start)) {
            pos.setIndex(start + symbols.getNaN().length());
            return Double.NaN;
        }
        String posPrefix = positivePrefix.expand(symbols);
        String negPrefix = negativePrefix.expand(symbols);
        boolean posMatch = text.startsWith(posPrefix, start);
        boolean negMatch = text.startsWith(negPrefix, start);
        if (posMatch && negMatch) {
            if (posPrefix.length() > negPrefix.length()) {
                negMatch = false;
            } else if (negPrefix.length() > posPrefix.length()) {
                posMatch = false;
            }
        }
        if (!posMatch && !negMatch) {
            pos.setErrorIndex(start);
            return null;
        }
        int numberStart = start + (posMatch ? posPrefix.length() : negPrefix.length());
        Scanned scanned = scan(text, numberStart);
        if (scanned == null) {
            pos.setErrorIndex(start);
            return null;
        }
        int end = scanned.end;
        String posSuffix = positiveSuffix.expand(symbols);
        String negSuffix = negativeSuffix.expand(symbols);
        if (posMatch && !text.startsWith(posSuffix, end)) {
            posMatch = false;
        }
        if (negMatch && !text.startsWith(negSuffix, end)) {
            negMatch = false;
        }
        // Equally long matches on both sides leave the sign unknown, and the JDK fails the parse.
        if (posMatch && negMatch) {
            if (posSuffix.length() > negSuffix.length()) {
                negMatch = false;
            } else if (negSuffix.length() > posSuffix.length()) {
                posMatch = false;
            } else {
                posMatch = false;
                negMatch = false;
            }
        }
        if (!posMatch && !negMatch) {
            pos.setErrorIndex(end);
            return null;
        }
        pos.setIndex(scanned.fraction >= 0 ? scanned.fraction
                : end + (posMatch ? posSuffix.length() : negSuffix.length()));
        return scanned.value(!posMatch);
    }

    /** The number part of parsed text. */
    private final class Scanned {
        boolean infinite;
        StringBuilder digits = new StringBuilder();
        /** The power of ten of the digits' last place. */
        long scale;
        int end;
        /** Where an integer parse met the decimal separator, which is where it leaves the position; -1 if nowhere. */
        int fraction = -1;

        Number value(boolean negative) {
            if (infinite || multiplier == 0) {
                if (!infinite && digits.isEmpty()) {
                    return Double.NaN;
                }
                return negative != multiplier < 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            }
            String text = digits.isEmpty() ? "0" : digits.toString();
            if (parseBigDecimal) {
                BigDecimal value = new BigDecimal(new BigInteger(text), (int) -scale);
                if (multiplier != 1) {
                    BigDecimal by = BigDecimal.valueOf(multiplier);
                    try {
                        value = value.divide(by);
                    } catch (ArithmeticException e) {
                        value = value.divide(by, getRoundingMode());
                    }
                }
                return negative ? value.negate() : value;
            }
            BigDecimal exact = new BigDecimal(new BigInteger(text), (int) Math.max(Math.min(-scale,
                    Integer.MAX_VALUE), Integer.MIN_VALUE));
            boolean zero = exact.signum() == 0;
            if (!(negative && zero) || isParseIntegerOnly()) {
                BigDecimal signed = negative ? exact.negate() : exact;
                BigInteger whole = null;
                if (signed.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) >= 0
                        && signed.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0) {
                    BigDecimal stripped = signed.stripTrailingZeros();
                    if (stripped.scale() <= 0) {
                        whole = stripped.toBigInteger();
                    }
                }
                if (whole != null) {
                    long value = whole.longValue();
                    if (multiplier == 1) {
                        return value;
                    }
                    if (value % multiplier == 0) {
                        return value / multiplier;
                    }
                    return divided(value);
                }
            }
            double value = Double.parseDouble(text + "E" + scale);
            if (negative) {
                value = -value;
            }
            return multiplier == 1 ? value : divided(value);
        }

        /**
         * The value over the multiplier, as a long when it is whole. An integer parse drops its
         * fraction.
         */
        private Number divided(double value) {
            double result = value / multiplier;
            long whole = (long) result;
            boolean negativeZero = result == 0 && 1 / result < 0;
            return isParseIntegerOnly() || result == whole && !negativeZero ? (Number) whole : (Number) result;
        }
    }

    /**
     * Reads digits, separators and an exponent from `start`; null when there are no digits. The
     * number ends at the last grouping separator when no digit follows it, even if a decimal
     * separator or an exponent does. An integer parse reads a fraction and the exponent after
     * it without using them, and fails on a number that starts with the decimal separator.
     */
    private Scanned scan(String text, int start) {
        Scanned scanned = new Scanned();
        if (text.startsWith(symbols.getInfinity(), start)) {
            scanned.infinite = true;
            scanned.end = start + symbols.getInfinity().length();
            return scanned;
        }
        boolean monetary = monetary();
        char decimalSeparator = monetary ? symbols.getMonetaryDecimalSeparator() : symbols.getDecimalSeparator();
        char groupSeparator = monetary ? symbols.getMonetaryGroupingSeparator() : symbols.getGroupingSeparator();
        char zero = symbols.getZeroDigit();
        int i = start;
        int openSeparator = -1;
        boolean sawDigit = false;
        boolean decimal = false;
        while (i < text.length()) {
            char c = text.charAt(i);
            int digit = c >= zero && c <= zero + 9 ? c - zero : Character.digit(c, 10);
            if (digit >= 0) {
                sawDigit = true;
                openSeparator = -1;
                if (scanned.fraction >= 0) {
                    // A zero before any other digit still counts toward a BigDecimal's scale.
                    if (digit == 0 && scanned.digits.isEmpty()) {
                        scanned.scale--;
                    }
                    i++;
                    continue;
                }
                if (digit != 0 || !scanned.digits.isEmpty()) {
                    scanned.digits.append((char) ('0' + digit));
                    if (decimal) {
                        scanned.scale--;
                    }
                } else if (decimal) {
                    scanned.scale--;
                }
                i++;
            } else if (c == decimalSeparator && !decimal) {
                if (isParseIntegerOnly()) {
                    if (i == start) {
                        return null;
                    }
                    scanned.fraction = i;
                }
                decimal = true;
                i++;
            } else if (c == groupSeparator && !decimal && isGroupingUsed()) {
                openSeparator = i;
                i++;
            } else {
                break;
            }
        }
        if (!sawDigit) {
            return null;
        }
        String exponentSymbol = symbols.getExponentSeparator();
        if (text.startsWith(exponentSymbol, i)) {
            int j = i + exponentSymbol.length();
            boolean negative = false;
            if (j < text.length() && text.charAt(j) == symbols.getMinusSign()) {
                negative = true;
                j++;
            }
            int digitsStart = j;
            long exponent = 0;
            while (j < text.length() && Character.digit(text.charAt(j), 10) >= 0) {
                exponent = Math.min(exponent * 10 + Character.digit(text.charAt(j), 10), Integer.MAX_VALUE);
                j++;
            }
            if (j > digitsStart) {
                if (scanned.fraction < 0) {
                    scanned.scale += negative ? -exponent : exponent;
                }
                i = j;
            }
        }
        scanned.end = openSeparator >= 0 ? openSeparator : i;
        return scanned;
    }
}
