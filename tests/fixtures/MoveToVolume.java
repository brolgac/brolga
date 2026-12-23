import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Moves a file, replacing the target when {@code args} names a third word. */
public class MoveToVolume {
    public static void main(String[] args) {
        Path source = Path.of(args[0]);
        Path target = Path.of(args[1]);
        try {
            if (args.length > 2) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
            System.out.println("moved");
        } catch (IOException e) {
            System.out.println("failed");
        }
    }
}
