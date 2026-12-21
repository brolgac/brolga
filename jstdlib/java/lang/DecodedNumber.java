package java.lang;

/**
 * The digits and radix of a string in the syntax {@code decode} accepts: an optional sign, then
 * {@code 0x}, {@code 0X} or {@code #} for hexadecimal, a leading {@code 0} for octal, or
 * nothing for decimal. A minus sign stays on the digits, so parsing them reaches the most
 * negative value.
 */
final class DecodedNumber {
    final String digits;
    final int radix;

    private DecodedNumber(String digits, int radix) {
        this.digits = digits;
        this.radix = radix;
    }

    static DecodedNumber of(String nm) {
        if (nm.isEmpty()) {
            throw new NumberFormatException("Zero length string");
        }
        int index = 0;
        boolean negative = false;
        char first = nm.charAt(0);
        if (first == '-' || first == '+') {
            negative = first == '-';
            index = 1;
        }
        int radix = 10;
        if (nm.startsWith("0x", index) || nm.startsWith("0X", index)) {
            index += 2;
            radix = 16;
        } else if (nm.startsWith("#", index)) {
            index += 1;
            radix = 16;
        } else if (nm.startsWith("0", index) && index + 1 < nm.length()) {
            index += 1;
            radix = 8;
        }
        if (nm.startsWith("-", index) || nm.startsWith("+", index)) {
            throw new NumberFormatException("Sign character in wrong position");
        }
        String digits = nm.substring(index);
        return new DecodedNumber(negative ? "-" + digits : digits, radix);
    }
}
