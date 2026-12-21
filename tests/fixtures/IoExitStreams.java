/** System.exit with output held in the standard streams' buffers. */
public class IoExitStreams {
    public static void main(String[] args) {
        System.out.print("printed ");
        System.out.write('h');
        System.err.write('e');
        System.err.println("err printed");
        System.out.write('i');
        System.exit(3);
    }
}
