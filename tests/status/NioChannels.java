import java.nio.ByteBuffer;

/** Missing: {@code ByteBuffer.allocateDirect}. */
public class NioChannels {
    public static void main(String[] args) {
        System.out.println(ByteBuffer.allocateDirect(16).capacity());
    }
}
