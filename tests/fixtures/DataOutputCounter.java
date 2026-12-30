import java.io.*;
public class DataOutputCounter {
    static class D extends DataOutputStream {
        D() { super(OutputStream.nullOutputStream()); }
        void set(int v) { written = v; }
        int get() { return written; }
    }
    interface Op { void run(D d) throws IOException; }
    public static void main(String[] args) throws IOException {
        String[] names = {"write(int)", "write(array)", "write(range)", "boolean", "byte", "short", "char", "int", "long", "float", "double", "bytes", "chars", "utf"};
        Op[] ops = {d -> d.write(1), d -> d.write(new byte[5]), d -> d.write(new byte[5], 1, 3), d -> d.writeBoolean(true), d -> d.writeByte(1),
            d -> d.writeShort(1), d -> d.writeChar(1), d -> d.writeInt(1), d -> d.writeLong(1), d -> d.writeFloat(1), d -> d.writeDouble(1),
            d -> d.writeBytes("abc"), d -> d.writeChars("abc"), d -> d.writeUTF("abc")};
        for (int i = 0; i < ops.length; i++) {
            var line = new StringBuilder(names[i] + ":");
            for (int start : new int[] {0, Integer.MAX_VALUE - 9, Integer.MAX_VALUE - 3, Integer.MAX_VALUE - 1, Integer.MAX_VALUE, -1, -100, Integer.MIN_VALUE}) {
                var d = new D(); d.set(start); ops[i].run(d);
                line.append(' ').append(d.get()).append('/').append(d.size()).append('/').append(d.get());
            }
            System.out.println(line);
        }
        var d = new D(); d.set(-5); System.out.println(d.size() + " " + d.get());
        var empty = new D(); empty.set(-5); empty.writeBytes(""); empty.write(new byte[0]); System.out.println(empty.get());
    }
}
