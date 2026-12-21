import java.io.*;

public class FileGaps415 {
    private static void result(String label, Throwing action) {
        try {
            action.run();
            System.out.println(label + ": ok");
        } catch (Exception e) {
            System.out.println(label + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private interface Throwing {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        result("short prefix", () -> File.createTempFile("ab", null));
        result("negative time", () -> new File("absent").setLastModified(-1));
        result("missing time", () -> System.out.println(new File("absent").setLastModified(0)));
        FileDescriptor empty = new FileDescriptor();
        System.out.println("empty fd " + empty.valid());
        System.out.println("standard fd " + FileDescriptor.in.valid() + " "
                + FileDescriptor.out.valid() + " " + FileDescriptor.err.valid());
        result("empty read", () -> new FileInputStream(empty).read());
        File file = File.createTempFile("gap", ".txt", new File("."));
        System.out.println("temp " + file.exists() + " " + file.getName().endsWith(".txt"));
        System.out.println("time " + file.setLastModified(1234000) + " " + file.lastModified());
        System.out.println("readable " + file.setReadable(true) + " " + file.setReadable(true, false));
        System.out.println("writable " + file.setWritable(true) + " " + file.setWritable(true, false));
        System.out.println("executable " + file.setExecutable(true) + " " + file.setExecutable(false, false));
        System.out.println("read only " + file.setReadOnly() + " " + file.setWritable(true));
        try (FileOutputStream out = new FileOutputStream(file)) {
            System.out.println("out fd " + out.getFD().valid());
            out.write(65);
        }
        try (FileInputStream in = new FileInputStream(file)) {
            System.out.println("in fd " + in.getFD().valid() + " " + in.read());
        }
        file.deleteOnExit();
    }
}
