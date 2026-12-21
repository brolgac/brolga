import java.io.Console;

/** Prompts on the terminal, or says there is none. */
public class ConsolePrompts {
    public static void main(String[] args) {
        Console c = System.console();
        if (c == null) {
            System.out.println("no console");
            return;
        }
        System.out.println("same " + (c == System.console()) + " terminal " + c.isTerminal() + " " + c.charset());
        System.out.println("name=" + c.readLine("name? "));
        char[] secret = c.readPassword("password %d? ", 1);
        System.out.println("password=" + new String(secret));
        System.out.println("again=" + c.readLine("again? "));

        // What shows when, between System.out and the console's buffered writer.
        System.out.print("A");
        c.printf("B");
        System.out.print("C");
        c.writer().print("D");
        System.out.print("E");
        c.writer().println("F");
        System.out.print("G");
        c.writer().write("H");
        System.out.print("I");
        c.writer().flush();
        System.out.println("J");
        c.format("%s %.2f%n", "é中", 1.5).printf("%d%n", 7).flush();

        System.out.println("end=" + c.readLine("end? "));
        System.out.println("last=" + (c.readPassword("last? ") == null ? "null" : "text"));
    }
}
