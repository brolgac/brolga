// A malformed number's message shows at most 1,000 units of the input: all of a shorter one, and
// for a longer one its first 497 units, " ... ", and its last 498.
public class NumberFormatMessageCap {
    static String input(int length) {
        char[] units = new char[length];
        for (int i = 0; i < length; i++) {
            units[i] = (char) (0x4e00 + i % 20000);
        }
        return new String(units);
    }

    // Repeated U+1F600, cut to `length` units, so the cuts of a long message fall inside pairs.
    static String emoji(int length) {
        char[] units = new char[length];
        for (int i = 0; i < length; i++) {
            units[i] = i % 2 == 0 ? '\uD83D' : '\uDE00';
        }
        return new String(units);
    }

    static void show(String name, int length, Runnable parse) {
        try {
            parse.run();
            System.out.println(name + " " + length + ": parsed");
        } catch (NumberFormatException e) {
            String message = e.getMessage();
            int n = message.length();
            String cut = n == 1020
                    ? Integer.toHexString(message.charAt(515)) + " "
                            + Integer.toHexString(message.charAt(521))
                    : "-";
            System.out.println(name + " " + length + ": " + n + " " + message.hashCode()
                    + " " + message.substring(0, Math.min(24, n)) + " "
                    + message.substring(Math.max(0, n - 12)) + " cut " + cut);
        }
    }

    public static void main(String[] args) {
        for (int length : new int[] {1, 999, 1000, 1001, 1002, 5000, 100000}) {
            String text = input(length);
            show("double", length, () -> Double.parseDouble(text));
            show("float", length, () -> Float.parseFloat(text));
        }
        for (int length : new int[] {1001, 1002, 1003, 1004}) {
            String text = emoji(length);
            show("emoji", length, () -> Double.parseDouble(text));
            show("emoji-float", length, () -> Float.parseFloat(text));
        }
        // Unpaired surrogates stay in the message, in the middle and at each cut.
        show("lone", 3, () -> Double.parseDouble("x\uD800y"));
        char[] lone = new char[1100];
        java.util.Arrays.fill(lone, 'a');
        lone[496] = '\uD800';
        lone[1100 - 498] = '\uDC00';
        String loneText = new String(lone);
        show("lone-cut", 1100, () -> Double.parseDouble(loneText));
        String blank = " ".repeat(3000);
        show("blank", 3000, () -> Double.parseDouble(blank));
        String padded = " ".repeat(1500) + "7x" + " ".repeat(1500);
        show("padded", 3000, () -> Double.parseDouble(padded));
        // Exceptions kept alive in bulk hold a bounded message each.
        Throwable[] kept = new Throwable[64];
        String big = "x".repeat(1 << 20);
        for (int i = 0; i < kept.length; i++) {
            try {
                Double.parseDouble(big);
            } catch (NumberFormatException e) {
                kept[i] = e;
            }
        }
        long total = 0;
        for (Throwable t : kept) {
            total += t.getMessage().length();
        }
        System.out.println(total);
    }
}
