import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Scanner;

/** Mixed token and line reads from System.in, end of input, and closing System.in. */
public class ScannerStdin {
    public static void main(String[] args) {
        Scanner in = new Scanner(System.in);
        System.out.println("first line: [" + (in.hasNextLine() ? in.nextLine() : "<none>") + "]");
        while (in.hasNext()) {
            if (in.hasNextInt()) {
                int v = in.nextInt();
                System.out.println("int " + v);
                if (v == 0) {
                    System.out.println("rest of line: [" + in.nextLine() + "]");
                }
            } else if (in.hasNextLong()) {
                System.out.println("long " + in.nextLong());
            } else if (in.hasNextDouble()) {
                System.out.println("double " + in.nextDouble());
            } else {
                try {
                    in.nextInt();
                } catch (NoSuchElementException e) {
                    System.out.println(e.getClass().getSimpleName() + ", token still there: " + in.next());
                }
            }
        }
        try {
            in.next();
        } catch (NoSuchElementException e) {
            System.out.println("next at end: " + e.getClass().getName() + ": " + e.getMessage());
        }
        System.out.println("hasNextLine at end: " + in.hasNextLine());
        try {
            in.nextLine();
        } catch (NoSuchElementException e) {
            System.out.println("nextLine at end: " + e.getMessage());
        }
        System.out.println("ioException: " + in.ioException());
        in.close();
        try {
            System.out.println("System.in.read: " + System.in.read());
        } catch (IOException e) {
            System.out.println("System.in after close: " + e.getMessage());
        }
        Scanner again = new Scanner(System.in);
        System.out.println("new scanner hasNextLine: " + again.hasNextLine());
        System.out.println("its ioException: " + (again.ioException() != null));
    }
}
