/** Prints each program argument as its UTF-16 code units, so decoding differences show. */
public class ProgramArguments {
    public static void main(String[] args) {
        System.out.println("count " + args.length);
        long chars = 0;
        int shown = 0;
        for (String arg : args) {
            chars += arg.length();
            if (shown++ >= 16) {
                continue;
            }
            StringBuilder units = new StringBuilder();
            for (int i = 0; i < arg.length(); i++) {
                units.append(' ').append(Integer.toHexString(arg.charAt(i)));
            }
            System.out.println("[" + arg.length() + "]" + units);
        }
        System.out.println("chars " + chars);
    }
}
