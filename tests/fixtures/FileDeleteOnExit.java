import java.io.File;
import java.io.FileWriter;

public class FileDeleteOnExit {
    public static void main(String[] args) throws Exception {
        File root = new File("root");
        root.mkdir();
        File child = new File(root, "child");
        child.createNewFile();
        root.deleteOnExit();
        child.deleteOnExit();
        File late = new File("late");
        if (args.length == 0 || !args[0].equals("plain")) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    Thread.sleep(20);
                    System.out.println("hook sees " + child.exists());
                    try (FileWriter writer = new FileWriter(child, true)) {
                        writer.write('x');
                    }
                    late.createNewFile();
                    late.deleteOnExit();
                    System.out.println("hook registered late");
                } catch (Exception error) {
                    System.out.println(error.getClass().getSimpleName() + ": " + error.getMessage());
                }
            }));
        }
        if (args.length > 0 && args[0].equals("exit")) {
            System.exit(0);
        }
        if (args.length > 0 && args[0].equals("halt")) {
            Runtime.getRuntime().halt(0);
        }
    }
}
