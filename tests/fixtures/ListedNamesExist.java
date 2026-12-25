import java.io.File;
import java.io.IOException;

/** Lists a folder whose file's name has a mark outside the BMP, and asks for the file listed. */
public class ListedNamesExist {
    public static void main(String[] args) throws IOException {
        File folder = new File("folder");
        folder.mkdir();
        String name = "a" + Character.toString(0x11f00) + "\u0301";
        System.out.println(new File(folder, name).createNewFile());
        for (File file : folder.listFiles()) {
            System.out.println(file.getName().equals(name) + " " + file.exists());
        }
    }
}
