// Recursion to a fixed depth with frames of about a kilobyte: each call passes 120 references,
// which compiled code passes on the stack and the interpreter holds as locals. The same reference
// fills every position, so compiled frames spill little. DEPTH overflows a 1 MiB stack and fits
// in a 2 MiB one, both natively and on the JVM's interpreter. With the argument `probe` the
// recursion has no end and the program prints the deepest level reached, to recalibrate DEPTH.
public class DefaultStack {
    static final int DEPTH = 1500;
    static int levels;

    static int down(
            int n,
            Object a0, Object a1, Object a2, Object a3, Object a4, Object a5, Object a6, Object a7,
            Object a8, Object a9, Object a10, Object a11, Object a12, Object a13, Object a14,
            Object a15, Object a16, Object a17, Object a18, Object a19, Object a20, Object a21,
            Object a22, Object a23, Object a24, Object a25, Object a26, Object a27, Object a28,
            Object a29, Object a30, Object a31, Object a32, Object a33, Object a34, Object a35,
            Object a36, Object a37, Object a38, Object a39, Object a40, Object a41, Object a42,
            Object a43, Object a44, Object a45, Object a46, Object a47, Object a48, Object a49,
            Object a50, Object a51, Object a52, Object a53, Object a54, Object a55, Object a56,
            Object a57, Object a58, Object a59, Object a60, Object a61, Object a62, Object a63,
            Object a64, Object a65, Object a66, Object a67, Object a68, Object a69, Object a70,
            Object a71, Object a72, Object a73, Object a74, Object a75, Object a76, Object a77,
            Object a78, Object a79, Object a80, Object a81, Object a82, Object a83, Object a84,
            Object a85, Object a86, Object a87, Object a88, Object a89, Object a90, Object a91,
            Object a92, Object a93, Object a94, Object a95, Object a96, Object a97, Object a98,
            Object a99, Object a100, Object a101, Object a102, Object a103, Object a104,
            Object a105, Object a106, Object a107, Object a108, Object a109, Object a110,
            Object a111, Object a112, Object a113, Object a114, Object a115, Object a116,
            Object a117, Object a118, Object a119) {
        levels++;
        if (n == 0) {
            return a0 == null ? 0 : 1;
        }
        return down(
                n - 1,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0,
                a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0, a0)
            + 1;
    }

    public static void main(String[] args) {
        boolean probe = args.length > 0 && args[0].equals("probe");
        try {
            int reached = down(
                    probe ? Integer.MAX_VALUE : DEPTH,
                    new Object(),
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null);
            System.out.println("depth " + DEPTH + " reached " + reached);
        } catch (StackOverflowError e) {
            System.out.println(probe ? "deepest " + levels : "depth " + DEPTH + " overflowed");
        }
    }
}
