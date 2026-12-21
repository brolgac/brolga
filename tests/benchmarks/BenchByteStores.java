/** Stores into byte arrays held in locals and fields, where the array's element kind is not known statically. */
public class BenchByteStores {
    static byte[] shared = new byte[1 << 12];

    static long fill(byte[] buf, int rounds) {
        int mask = buf.length - 1;
        long sum = 0;
        for (int r = 0; r < rounds; r++) {
            for (int i = 0; i < buf.length; i++) {
                buf[(i + r) & mask] = (byte) (i * 31 + r);
            }
            sum += buf[r & mask];
        }
        return sum;
    }

    public static void main(String[] args) {
        long total = 0;
        byte[] local = new byte[1 << 12];
        for (int k = 0; k < 20; k++) {
            total += fill(local, 20000);
            total += fill(shared, 20000);
        }
        System.out.println(total);
    }
}
