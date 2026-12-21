import java.util.Scanner;

/**
 * Prompts printed without a newline, each followed by a read from System.in. Run on a pipe, the
 * next line is sent only after the prompt appears, so a prompt held back or a read that waits for
 * more than its line stops the run. Every prompt ends with ": " or "> " and is followed by a read
 * that waits for input; a prompt answered from input already read would race with the driver.
 */
public class ScannerPrompt {
    public static void main(String[] args) {
        Scanner in = new Scanner(System.in);
        System.out.print("Name: ");
        String name = in.nextLine();
        System.out.print("Age: ");
        int age = -1;
        if (in.hasNextInt()) {
            age = in.nextInt();
        } else {
            System.out.println(in.hasNext() ? "Not a number: " + in.next() : "No age.");
        }
        System.out.println("Hello " + name + ", " + age + ".");
        int total = 0;
        while (true) {
            System.out.printf("Total %d, next number or 0> ", total);
            if (!in.hasNextInt()) {
                System.out.println(in.hasNext() ? "not a number: " + in.next() : "end of input");
                break;
            }
            int v = in.nextInt();
            if (v == 0) {
                break;
            }
            total += v;
        }
        // After nextInt the rest of that line is still unread, so this returns it at once. Output
        // that does not wait for input never ends like a prompt, so the driver cannot answer it.
        System.out.println("Rest of that line: [" + (in.hasNextLine() ? in.nextLine() : "<none>") + "]");
        System.out.print("Word: ");
        System.out.println(in.hasNext() ? in.next() : "<none>");
        System.out.println("After the word: [" + (in.hasNextLine() ? in.nextLine() : "<none>") + "]");
        System.out.print("Line: ");
        System.out.println(in.hasNextLine() ? "[" + in.nextLine() + "]" : "<none>");
        System.out.println("Bye.");
    }
}
