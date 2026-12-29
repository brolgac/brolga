import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.Serializable;

/**
 * javac adds $deserializeLambda$ here, which calls methods that the library lacks. Reading an object
 * is the unsupported part.
 */
public class LambdaReader {
    static Object read(InputStream in) throws Exception {
        return new ObjectInputStream(in).readObject();
    }

    public static void main(String[] args) throws Exception {
        Runnable task = (Runnable & Serializable) () -> System.out.println("ran");
        task.run();
        read(System.in);
    }
}
