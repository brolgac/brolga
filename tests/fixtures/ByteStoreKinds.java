/** Byte and boolean array stores whose array kind the optimizer can read from a type fact. */
public class ByteStoreKinds {
    static void fromParameter(byte[] b, boolean[] z, int i) {
        b[0] = (byte) i;
        z[0] = true;
    }

    static void fromAllocation(int i) {
        byte[] b = new byte[2];
        boolean[] z = new boolean[2];
        b[1] = (byte) i;
        z[1] = true;
        System.out.println(b[1] + " " + z[1]);
    }

    public static void main(String[] args) {
        byte[] b = new byte[3];
        boolean[] z = new boolean[1];
        fromParameter(b, z, args.length + 1);
        fromAllocation(7);
        b[2] = (byte) args.length;
        System.out.println(b[0] + " " + b[2] + " " + z[0]);
    }
}
