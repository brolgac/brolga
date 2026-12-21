import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;

/** Not planned: Java serialization needs deep reflection and is a known security hazard. */
public class Serialization {
    public static void main(String[] args) throws IOException {
        new ObjectOutputStream(new ByteArrayOutputStream()).writeObject("text");
    }
}
