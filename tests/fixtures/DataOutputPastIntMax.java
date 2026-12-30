import java.io.*;

/** size() after more bytes than an int holds, without a call in between. */
public class DataOutputPastIntMax {
    public static void main(String[] args) throws IOException {
        byte[] block = new byte[1 << 20];
        for (int more : new int[] {0, 5}) {
            DataOutputStream out = new DataOutputStream(OutputStream.nullOutputStream());
            for (int i = 0; i < 4096; i++) {
                out.write(block, 0, block.length);
            }
            out.write(block, 0, more);
            System.out.println(more + " " + out.size());
        }
    }
}
