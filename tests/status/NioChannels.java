import java.nio.ByteBuffer;

/** Missing: {@code java.nio.channels} and {@code ByteBuffer.allocateDirect}. */
public class NioChannels {
    public static void main(String[] args) {
        System.out.println(ByteBuffer.allocateDirect(16).capacity());
    }
}
