import java.io.File;
import java.io.FileInputStream;

public class FileDeleteSignals {
    public static void main(String[] args) throws Exception {
        File file = new File("kept");
        file.createNewFile();
        file.deleteOnExit();
        String mode = System.getenv("MODE");
        if ("deadlock".equals(mode)) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("in hook");
                try {
                    Thread.currentThread().join();
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
            }));
            return;
        }
        System.out.println("ready");
        if ("read".equals(mode)) {
            System.in.read();
        } else if ("open".equals(mode)) {
            new FileInputStream("fifo").close();
        } else if ("write".equals(mode)) {
            byte[] bytes = new byte[8192];
            for (;;) {
                System.out.write(bytes);
            }
        }
    }
}
