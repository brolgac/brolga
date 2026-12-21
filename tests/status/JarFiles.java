import java.util.jar.JarFile;

/** Missing: {@code java.util.jar}. */
public class JarFiles {
    public static void main(String[] args) throws Exception {
        try (JarFile jar = new JarFile("archive.jar")) {
            System.out.println(jar.size());
        }
    }
}
