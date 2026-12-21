package java.util;

import brolga.internal.LocaleSupport;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits text into tokens and lines and parses numbers from them. The behaviour follows the JDK
 * API documentation and the probe programs {@code tests/probes/Scanner*.java}, run on the JVM.
 *
 * <p>Characters read from the source wait in a buffer until a token or line is returned. The
 * scanner asks the source for more only when the buffer cannot answer the current call, and then
 * makes one read call, which returns what the source has ready. So a program that prints a prompt
 * and then reads a line from {@code System.in} blocks only for that line, as on the JVM.
 *
 * <p>Numbers use the US English forms, which is this library's only locale: an optional sign,
 * decimal digits of any script with optional groups of three after a comma, a point, an exponent,
 * {@code NaN} and {@code Infinity}. When the default format locale is one the library has no data
 * for, a number written with separators throws, since the locale decides what it means. Radixes
 * other than ten, {@code useLocale}, and the {@code find} and {@code skip} methods are not
 * provided.
 */
public final class Scanner implements Iterator<String>, Closeable {
    private static final String WHITESPACE = "\\p{javaWhitespace}+";

    /** Where characters come from, or null for a string source, which starts at end of input. */
    private Readable source;

    /** Characters read and not yet consumed are {@code buf[start..end)}. */
    private char[] buf;
    private int start;
    private int end;
    private boolean endOfInput;
    private boolean closed;
    private IOException lastException;

    /**
     * The delimiter, or null for the default, Java whitespace. The default is scanned without the
     * regex engine, so a program that never sets a delimiter does not compile it.
     */
    private Pattern delimiter;

    /** The token {@link #findToken} found: {@code buf[tokenStart..tokenEnd)}. */
    private int tokenStart;
    private int tokenEnd;

    /**
     * The default format locale when the scanner was made or last reset, in which the JVM reads
     * numbers.
     */
    private Locale locale = Locale.getDefault(Locale.Category.FORMAT);
    private boolean knowsSeparators = LocaleSupport.hasScannerSeparators(locale);

    public Scanner(Readable source) {
        this.source = Objects.requireNonNull(source, "source");
        this.buf = new char[1024];
    }

    public Scanner(InputStream source) {
        this(new InputStreamReader(Objects.requireNonNull(source)));
    }

    public Scanner(InputStream source, String charsetName) {
        this(source, charsetFor(Objects.requireNonNull(charsetName, "charsetName")));
    }

    public Scanner(InputStream source, Charset charset) {
        this(new InputStreamReader(Objects.requireNonNull(source), charset));
    }

    public Scanner(String source) {
        this.buf = Objects.requireNonNull(source).toCharArray();
        this.end = buf.length;
        this.endOfInput = true;
    }

    private static Charset charsetFor(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e);
        }
    }

    // --- Configuration ---

    public Pattern delimiter() {
        return delimiter != null ? delimiter : Pattern.compile(WHITESPACE);
    }

    public Scanner useDelimiter(Pattern pattern) {
        delimiter = pattern;
        return this;
    }

    public Scanner useDelimiter(String pattern) {
        delimiter = Pattern.compile(pattern);
        return this;
    }

    public Scanner reset() {
        delimiter = null;
        locale = Locale.getDefault(Locale.Category.FORMAT);
        knowsSeparators = LocaleSupport.hasScannerSeparators(locale);
        return this;
    }

    public Scanner useLocale(Locale newLocale) {
        locale = Objects.requireNonNull(newLocale);
        knowsSeparators = LocaleSupport.hasScannerSeparators(locale);
        return this;
    }

    public IOException ioException() {
        return lastException;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (source instanceof Closeable c) {
            try {
                c.close();
            } catch (IOException e) {
                lastException = e;
            }
        }
        source = null;
        buf = null;
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Scanner closed");
        }
    }

    // --- Input ---

    /**
     * Makes one read call on the source and appends what it returns. At end of input, or when the
     * source throws, sets {@link #endOfInput}; the exception is kept for {@link #ioException}.
     */
    private void readMore() {
        if (start > 0) {
            System.arraycopy(buf, start, buf, 0, end - start);
            end -= start;
            tokenStart -= start;
            tokenEnd -= start;
            start = 0;
        }
        if (end == buf.length) {
            buf = Arrays.copyOf(buf, buf.length * 2);
        }
        int n;
        try {
            n = source.read(CharBuffer.wrap(buf, end, buf.length - end));
        } catch (IOException e) {
            lastException = e;
            n = -1;
        }
        if (n < 0) {
            endOfInput = true;
        } else {
            end += n;
        }
    }

    // --- Tokens ---

    /**
     * Finds the next token without consuming it and records it in {@link #tokenStart} and
     * {@link #tokenEnd}. One delimiter before the token is skipped, so a delimiter that can match
     * a single character yields an empty token between two adjacent matches. Returns false at end
     * of input.
     */
    private boolean findToken() {
        ensureOpen();
        while (true) {
            boolean found = delimiter == null ? findWhitespaceToken() : findDelimitedToken();
            if (found) {
                return true;
            }
            if (endOfInput) {
                return false;
            }
            readMore();
        }
    }

    /**
     * Finds a token between runs of Java whitespace in the buffer. Returns false when the buffer
     * holds no whole token yet; at end of input, the last token ends where the input does.
     */
    private boolean findWhitespaceToken() {
        int i = start;
        while (i < end && Character.isWhitespace(buf[i])) {
            i++;
        }
        if (i == end) {
            return false;
        }
        int j = i;
        while (j < end && !Character.isWhitespace(buf[j])) {
            j++;
        }
        if (j == end && !endOfInput) {
            return false;
        }
        tokenStart = i;
        tokenEnd = j;
        return true;
    }

    /**
     * Finds a token ended by the delimiter pattern. A match that reaches the end of the buffer
     * before input ends could change with more input, so it does not count yet.
     */
    private boolean findDelimitedToken() {
        Matcher m = delimiter.matcher(new Chars());
        m.useTransparentBounds(true).useAnchoringBounds(false);
        m.region(start, end);
        boolean skipped = m.lookingAt();
        if (m.hitEnd() && !endOfInput) {
            return false;
        }
        int from = skipped ? m.end() : start;
        // No token starts at the end of the buffer, even where the delimiter can match empty.
        if (from == end) {
            return false;
        }
        m.region(from, end);
        boolean ends = m.find();
        // A delimiter may match without consuming the first character of a token.
        while (ends && m.start() == from && m.end() == from) {
            ends = m.find();
        }
        if (ends) {
            tokenStart = from;
            tokenEnd = m.start();
            return true;
        }
        if (!endOfInput) {
            return false;
        }
        tokenStart = from;
        tokenEnd = end;
        return true;
    }

    /** The scanner's unconsumed buffer as a char sequence, indexed like {@link #buf}. */
    private final class Chars implements CharSequence {
        @Override
        public int length() {
            return end;
        }

        @Override
        public char charAt(int index) {
            return buf[index];
        }

        @Override
        public CharSequence subSequence(int from, int to) {
            return new String(buf, from, to - from);
        }

        @Override
        public String toString() {
            return new String(buf, 0, end);
        }
    }

    private String token() {
        return new String(buf, tokenStart, tokenEnd - tokenStart);
    }

    /**
     * The next token, not consumed. At end of input, consumes the delimiters left and throws
     * NoSuchElementException.
     */
    private String peekToken() {
        if (!findToken()) {
            start = end;
            throw new NoSuchElementException();
        }
        return token();
    }

    private void consumeToken() {
        start = tokenEnd;
    }

    @Override
    public boolean hasNext() {
        return findToken();
    }

    @Override
    public String next() {
        String t = peekToken();
        consumeToken();
        return t;
    }

    public boolean hasNext(String pattern) {
        return hasNext(Pattern.compile(pattern));
    }

    public String next(String pattern) {
        return next(Pattern.compile(pattern));
    }

    public boolean hasNext(Pattern pattern) {
        Objects.requireNonNull(pattern);
        return findToken() && pattern.matcher(token()).matches();
    }

    public String next(Pattern pattern) {
        Objects.requireNonNull(pattern);
        String t = peekToken();
        if (!pattern.matcher(t).matches()) {
            throw new InputMismatchException();
        }
        consumeToken();
        return t;
    }

    @Override
    public void remove() {
        throw new UnsupportedOperationException();
    }

    // --- Lines ---

    /**
     * The index of the next line separator at or after {@link #start}, or -1 if the buffer holds
     * none yet. A carriage return at the end of the buffer waits for more input, since a line
     * feed may follow it.
     */
    private int findLineEnd() {
        ensureOpen();
        while (true) {
            for (int i = start; i < end; i++) {
                char c = buf[i];
                if (c == '\n' || c == '\u2028' || c == '\u2029' || c == '\u0085') {
                    return i;
                }
                if (c == '\r' && (i + 1 < end || endOfInput)) {
                    return i;
                }
            }
            if (endOfInput) {
                return -1;
            }
            readMore();
        }
    }

    public boolean hasNextLine() {
        return findLineEnd() >= 0 || start < end;
    }

    public String nextLine() {
        int i = findLineEnd();
        if (i < 0) {
            if (start == end) {
                throw new NoSuchElementException("No line found");
            }
            i = end;
        }
        String line = new String(buf, start, i - start);
        int next = i;
        if (i < end) {
            next = buf[i] == '\r' && i + 1 < end && buf[i + 1] == '\n' ? i + 2 : i + 1;
        }
        start = next;
        return line;
    }

    // --- Numbers ---

    public boolean hasNextBoolean() {
        return findToken() && isBoolean(token());
    }

    public boolean nextBoolean() {
        String t = peekToken();
        if (!isBoolean(t)) {
            throw new InputMismatchException();
        }
        consumeToken();
        return t.equalsIgnoreCase("true");
    }

    private static boolean isBoolean(String t) {
        return t.equalsIgnoreCase("true") || t.equalsIgnoreCase("false");
    }

    public boolean hasNextByte() {
        return hasInteger(Byte.MIN_VALUE, Byte.MAX_VALUE);
    }

    public boolean hasNextShort() {
        return hasInteger(Short.MIN_VALUE, Short.MAX_VALUE);
    }

    public boolean hasNextInt() {
        return hasInteger(Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    public boolean hasNextLong() {
        return hasInteger(Long.MIN_VALUE, Long.MAX_VALUE);
    }

    private boolean hasInteger(long min, long max) {
        if (!findToken()) {
            return false;
        }
        String digits = integerForm(token());
        if (digits == null) {
            return false;
        }
        try {
            long v = Long.parseLong(digits);
            return v >= min && v <= max;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public byte nextByte() {
        String digits = nextIntegerForm();
        byte v;
        try {
            v = Byte.parseByte(digits);
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    public short nextShort() {
        String digits = nextIntegerForm();
        short v;
        try {
            v = Short.parseShort(digits);
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    public int nextInt() {
        String digits = nextIntegerForm();
        int v;
        try {
            v = Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    public long nextLong() {
        String digits = nextIntegerForm();
        long v;
        try {
            v = Long.parseLong(digits);
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    /** The next token's {@link #integerForm}, not consumed. */
    private String nextIntegerForm() {
        String digits = integerForm(peekToken());
        if (digits == null) {
            throw new InputMismatchException();
        }
        return digits;
    }

    public boolean hasNextFloat() {
        return hasNextDouble();
    }

    public float nextFloat() {
        float v;
        try {
            v = Float.parseFloat(nextDecimalForm());
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    public boolean hasNextDouble() {
        if (!findToken()) {
            return false;
        }
        String s = decimalForm(token());
        if (s == null) {
            return false;
        }
        try {
            Double.parseDouble(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public double nextDouble() {
        double v;
        try {
            v = Double.parseDouble(nextDecimalForm());
        } catch (NumberFormatException e) {
            throw new InputMismatchException(e.getMessage());
        }
        consumeToken();
        return v;
    }

    /** The next token's {@link #decimalForm}, not consumed. */
    private String nextDecimalForm() {
        String s = decimalForm(peekToken());
        if (s == null) {
            throw new InputMismatchException();
        }
        return s;
    }

    /**
     * The token as a sign and digits for the parse methods of the integer classes, with group
     * commas removed and the digits left in their own script, or null if the token is not an
     * integer. The digits are either a plain run or a nonzero digit followed by up to two more
     * and then groups of a comma and three digits.
     */
    private String integerForm(String t) {
        checkSeparators(t);
        int i = t.startsWith("+") || t.startsWith("-") ? 1 : 0;
        int after = numeral(t, i);
        if (after != t.length() || after == i) {
            return null;
        }
        return t.replace(",", "");
    }

    /**
     * The index after the numeral that starts at {@code i}, or {@code i} if none does. A numeral
     * is a run of decimal digits, or a grouped form: one to three digits, the first nonzero,
     * then groups of a comma and exactly three digits.
     */
    private static int numeral(String t, int i) {
        int j = i;
        while (j < t.length() && Character.digit(t.charAt(j), 10) >= 0) {
            j++;
        }
        if (j == t.length() || t.charAt(j) != ',') {
            return j;
        }
        if (j == i || j - i > 3 || Character.digit(t.charAt(i), 10) == 0) {
            return i;
        }
        while (j < t.length() && t.charAt(j) == ',') {
            int k = j + 1;
            while (k < t.length() && k - j <= 3 && Character.digit(t.charAt(k), 10) >= 0) {
                k++;
            }
            if (k - j != 4) {
                return i;
            }
            j = k;
        }
        return j < t.length() && Character.digit(t.charAt(j), 10) >= 0 ? i : j;
    }

    /**
     * The token as text for {@link Double#parseDouble}, or null if the token is not a decimal
     * number. Decimal forms are an optional sign then {@code NaN}, {@code Infinity}, or a numeral
     * with an optional point and fraction (or a point and a fraction alone), and an optional
     * exponent. Group commas are removed and digits of every script become ASCII digits. The
     * locale's infinity sign, U+221E, has a decimal form too, but does not parse, so a token
     * that is one is a mismatch with the parse error's message.
     */
    private String decimalForm(String t) {
        checkSeparators(t);
        int i = t.startsWith("+") || t.startsWith("-") ? 1 : 0;
        String rest = t.substring(i);
        if (rest.equals("NaN") || rest.equals("Infinity") || rest.equals("\u221e")) {
            return t;
        }
        int j = numeral(t, i);
        boolean whole = j > i;
        boolean fraction = false;
        if (j < t.length() && t.charAt(j) == '.') {
            int k = digits(t, j + 1);
            fraction = k > j + 1;
            j = k;
        }
        if (!whole && !fraction) {
            return null;
        }
        if (j < t.length() && (t.charAt(j) == 'e' || t.charAt(j) == 'E')) {
            int k = j + 1;
            if (k < t.length() && (t.charAt(k) == '+' || t.charAt(k) == '-')) {
                k++;
            }
            int e = digits(t, k);
            if (e == k) {
                return null;
            }
            j = e;
        }
        if (j != t.length()) {
            return null;
        }
        StringBuilder b = new StringBuilder(t.length());
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            int d = Character.digit(c, 10);
            if (d >= 0) {
                b.append((char) ('0' + d));
            } else if (c != ',') {
                b.append(c);
            }
        }
        return b.toString();
    }

    /**
     * The characters that some locale uses to group digits, to separate a fraction, or to mark a
     * sign, across the JDK's locales: the comma, the point, the Arabic comma and decimal and
     * thousands separators, the no-break and narrow no-break spaces, the right single quote, the
     * minus sign, and the bidirectional marks that precede a sign.
     */
    private static final String SEPARATORS =
            ",.\u00a0\u202f\u2019\u060c\u066b\u066c\u2212\u200e\u200f\u061c";

    /**
     * Throws if the token may be a number whose meaning depends on the locale. A sign, digits
     * and an exponent read alike in every locale, as do {@code NaN} and {@code Infinity}. A
     * token with a letter other than the exponent's is not a number in any locale this library
     * could read, and neither is one with two separators in a row between digits.
     */
    private void checkSeparators(String t) {
        if (knowsSeparators) {
            return;
        }
        boolean digit = false;
        boolean separator = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.digit(c, 10) >= 0) {
                digit = true;
            } else if (SEPARATORS.indexOf(c) >= 0) {
                if (digit && i + 1 < t.length() && SEPARATORS.indexOf(t.charAt(i + 1)) >= 0
                        && separatorsEndAtDigit(t, i + 1)) {
                    return;
                }
                separator = true;
            } else if (c != 'e' && c != 'E' && c != '+' && c != '-') {
                return;
            }
        }
        if (digit && separator) {
            LocaleSupport.requireNumberData(locale);
            throw LocaleSupport.missing("number formatting data for locale " + locale
                    + ", which reading \"" + t + "\" needs", locale);
        }
    }

    /** Whether the run of separators that includes index {@code i} is followed by a digit. */
    private static boolean separatorsEndAtDigit(String t, int i) {
        while (i < t.length() && SEPARATORS.indexOf(t.charAt(i)) >= 0) {
            i++;
        }
        return i < t.length() && Character.digit(t.charAt(i), 10) >= 0;
    }

    /** The index after the run of decimal digits that starts at {@code i}. */
    private static int digits(String t, int i) {
        while (i < t.length() && Character.digit(t.charAt(i), 10) >= 0) {
            i++;
        }
        return i;
    }
}
