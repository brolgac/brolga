// Prints the arguments main receives, then allocates enough to exercise the array they arrive in.

public class MainArgs {
    public static void main(String[] args) {
        System.out.println("count " + args.length);
        for (int i = 0; i < args.length; i++) {
            System.out.println(i + ": [" + args[i] + "] length " + args[i].length());
        }
        StringBuilder joined = new StringBuilder();
        for (int round = 0; round < 50; round++) {
            for (String arg : args) {
                joined.append(arg).append('|');
            }
        }
        System.out.println("joined " + joined.length());
        String[] copy = args.clone();
        System.out.println("copy " + (copy != args) + " " + copy.length);
    }
}
