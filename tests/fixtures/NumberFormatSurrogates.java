// A malformed number's message keeps each unpaired surrogate of the input, high or low, at the
// start, the middle and the end, as the JVM's message does.
public class NumberFormatSurrogates {
    interface Parse {
        void run(String text);
    }

    static void show(String name, String text, Parse parse) {
        try {
            parse.run(text);
            System.out.println(name + ": parsed");
        } catch (NumberFormatException e) {
            StringBuilder units = new StringBuilder();
            String message = e.getMessage();
            for (int i = 0; i < message.length(); i++) {
                units.append(Integer.toHexString(message.charAt(i))).append(' ');
            }
            System.out.println(name + ": " + message.length() + " " + units);
        }
    }

    public static void main(String[] args) {
        String[] inputs = {
            "\uD800", "\uDC00", "1\uD800", "\uDC001", "1\uD8002", "1\uDC002", "1\uD800\uD800",
            "\uDC00\uDC00", "\uDC00\uD800", "1😀x", "x\uD83D",
        };
        for (String input : inputs) {
            String label = Integer.toHexString(input.charAt(0)) + "/" + input.length();
            show("int " + label, input, Integer::parseInt);
            show("long " + label, input, Long::parseLong);
            show("double " + label, input, Double::parseDouble);
            show("float " + label, input, Float::parseFloat);
        }
    }
}
