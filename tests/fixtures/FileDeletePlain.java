import java.io.File;

public class FileDeletePlain {
    public static void main(String[] args) throws Exception {
        File file = new File("gone");
        file.createNewFile();
        file.deleteOnExit();
    }
}
