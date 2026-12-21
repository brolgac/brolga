// Run with -Dgreeting=hello, which the JVM takes as an option and a built binary as an argument.
public class SystemPropertyOption {
    public static void main(String[] args) {
        System.out.println("greeting=" + System.getProperty("greeting") + " arguments=" + args.length);
    }
}
