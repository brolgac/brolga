import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * RandomAccessFile: open modes and their errors, positions, every primitive, lines, modified
 * UTF-8, lengths, and what a closed file still allows. Runs in a scratch directory.
 */
public class FileRandomAccess {
    interface Action {
        Object run() throws Exception;
    }

    /** A null pointer's message names a variable on the JVM, so only its class is compared. */
    static void t(String label, Action action) {
        String cwd = System.getProperty("user.dir");
        try {
            System.out.println(label + " -> " + String.valueOf(action.run()).replace(cwd, "<cwd>"));
        } catch (NullPointerException e) {
            System.out.println(label + " !! NullPointerException");
        } catch (Exception e) {
            String message = String.valueOf(e.getMessage()).replace(cwd, "<cwd>");
            System.out.println(label + " !! " + e.getClass().getName() + ": " + message);
        }
    }

    public static void main(String[] args) throws Exception {
        String f = "f.bin";
        Files.createDirectory(Path.of("dir"));
        t("mode x", () -> new RandomAccessFile(f, "x"));
        t("mode null", () -> new RandomAccessFile(f, null));
        t("mode empty", () -> new RandomAccessFile(f, ""));
        t("mode RW", () -> new RandomAccessFile(f, "RW"));
        t("mode rwx", () -> new RandomAccessFile(f, "rwx"));
        t("mode checked before name", () -> new RandomAccessFile((File) null, "x"));
        t("mode checked before the file", () -> new RandomAccessFile("nope", "x"));
        t("name null", () -> new RandomAccessFile((String) null, "r"));
        t("file null", () -> new RandomAccessFile((File) null, "r"));
        t("nul", () -> new RandomAccessFile("a\0b", "r"));
        t("missing r", () -> new RandomAccessFile("nope", "r").length());
        t("missing dir rw", () -> new RandomAccessFile("nodir/x", "rw"));
        t("dir r", () -> new RandomAccessFile("dir", "r"));
        t("dir rw", () -> new RandomAccessFile("dir", "rw"));
        t("created rw", () -> {
            try (RandomAccessFile x = new RandomAccessFile(f, "rw")) {
                return x.length() + " " + x.getFilePointer();
            }
        });
        try (RandomAccessFile x = new RandomAccessFile(f, "rw")) {
            x.writeInt(0x01020304); x.writeLong(-2L); x.writeShort(-3); x.writeChar('é'); x.writeBoolean(true); x.writeByte(200);
            x.writeFloat(1.5f); x.writeDouble(-2.25); x.writeUTF("héllo \u0000 € 😀"); x.writeBytes("abcŁ"); x.writeChars("xy");
            t("len", () -> x.length() + " " + x.getFilePointer());
            x.seek(0);
            t("readInt", () -> Integer.toHexString(x.readInt()));
            t("readLong", () -> x.readLong());
            t("readShort", () -> x.readShort());
            t("readChar", () -> x.readChar());
            t("readBoolean", () -> x.readBoolean());
            t("readUnsignedByte", () -> x.readUnsignedByte());
            t("readFloat", () -> x.readFloat());
            t("readDouble", () -> x.readDouble());
            t("readUTF", () -> x.readUTF().codePoints().boxed().toList());
            t("readFully", () -> { byte[] b = new byte[4]; x.readFully(b); return new String(b, "ISO-8859-1") + " " + x.getFilePointer(); });
            t("readFully overrun", () -> { byte[] b = new byte[100]; x.readFully(b); return 0; });
            t("pointer after overrun", () -> x.getFilePointer());
            x.seek(x.length());
            t("read eof", () -> x.read());
            t("read arr eof", () -> x.read(new byte[3]));
            t("read len0 eof", () -> x.read(new byte[3], 0, 0));
            t("readInt eof", () -> x.readInt());
            t("readLine eof", () -> x.readLine());
            t("readUTF eof", () -> x.readUTF());
            t("readBoolean eof", () -> x.readBoolean());
            t("seek neg", () -> { x.seek(-1); return 0; });
            t("seek past", () -> { x.seek(1000); return x.getFilePointer() + " " + x.length() + " " + x.read(); });
            t("write past", () -> { x.write(7); return x.getFilePointer() + " " + x.length(); });
            t("skipBytes neg", () -> x.skipBytes(-5) + " " + x.getFilePointer());
            t("skipBytes", () -> { x.seek(10); return x.skipBytes(5) + " " + x.getFilePointer(); });
            t("skipBytes past end", () -> { x.seek(x.length() - 3); return x.skipBytes(100) + " " + x.getFilePointer(); });
            t("read bounds", () -> x.read(new byte[3], 2, 2));
            t("read neg off", () -> x.read(new byte[3], -1, 2));
            t("read neg len", () -> x.read(new byte[3], 0, -1));
            t("read null", () -> x.read(null));
            t("read null2", () -> x.read(null, 0, 0));
            t("write bounds", () -> { x.write(new byte[3], 2, 2); return 0; });
            t("write null", () -> { x.write((byte[]) null); return 0; });
            t("write neg", () -> { x.write(new byte[3], 1, -1); return 0; });
            t("readFully bounds", () -> { x.readFully(new byte[3], 2, 2); return 0; });
            t("readFully null", () -> { x.readFully(null); return 0; });
            t("writeUTF null", () -> { x.writeUTF(null); return 0; });
            t("writeBytes null", () -> { x.writeBytes(null); return 0; });
            t("writeChars null", () -> { x.writeChars(null); return 0; });
            t("writeUTF long", () -> { x.writeUTF("a".repeat(65536)); return 0; });
            t("writeUTF long 3byte", () -> { x.writeUTF("€".repeat(21846)); return 0; });
            t("writeUTF max", () -> { long p = x.getFilePointer(); x.writeUTF("a".repeat(65535)); return x.getFilePointer() - p; });
            t("setLength shrink", () -> { x.seek(20); x.setLength(10); return x.length() + " " + x.getFilePointer(); });
            t("setLength grow", () -> { x.setLength(40); x.seek(10); return x.length() + " " + x.getFilePointer() + " " + x.read(); });
            t("setLength neg", () -> { x.setLength(-1); return 0; });
            t("setLength 0", () -> { x.setLength(0); return x.length() + " " + x.getFilePointer(); });
            t("seek mid", () -> { x.write("one\r\ntwo\rthree\nfour\r\r\nlast".getBytes("ISO-8859-1")); x.seek(0); return 0; });
            for (int i = 0; i < 7; i++) t("readLine", () -> x.readLine() + " @" + x.getFilePointer());
            t("readLine latin1", () -> { x.setLength(0); x.write(new byte[] {(byte) 0xe9, 0x41, (byte) 0xff, 10}); x.seek(0); String s = x.readLine(); return s.chars().boxed().toList(); });
            t("write(int)", () -> { x.setLength(0); x.write(0x1ff); x.seek(0); return x.read(); });
            t("read after write", () -> { x.seek(0); byte[] b = new byte[10]; return x.read(b) + " " + x.read(b, 0, 0); });
                        t("close", () -> { x.close(); x.close(); return 0; });
            t("read closed", () -> x.read());
            t("readInt closed", () -> x.readInt());
            t("write closed", () -> { x.write(1); return 0; });
            t("length closed", () -> x.length());
            t("seek closed", () -> { x.seek(0); return 0; });
            t("getFilePointer closed", () -> x.getFilePointer());
            t("setLength closed", () -> { x.setLength(0); return 0; });
            t("skipBytes closed", () -> x.skipBytes(1));
            t("read len0 closed", () -> x.read(new byte[1], 0, 0));
            t("readLine closed", () -> x.readLine());
        }
        t("r write", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { x.write(1); return 0; } });
        t("r setLength", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { x.setLength(0); return 0; } });
        t("r setLength same", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { x.setLength(x.length()); return 0; } });
        t("r writeInt", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { x.writeInt(1); return 0; } });
        t("r write empty arr", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { x.write(new byte[0]); return 0; } });
        t("rws", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "rws")) { x.write(1); return x.length(); } });
        t("rwd", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "rwd")) { x.write(1); return x.length(); } });
        t("File ctor", () -> { try (RandomAccessFile x = new RandomAccessFile(new File(f), "r")) { return x.length(); } });
        t("preserves", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "rw")) { return x.length(); } });
        t("locked r", () -> new RandomAccessFile("locked", "r"));
        t("locked rw", () -> new RandomAccessFile("locked", "rw"));
        t("locked folder", () -> new RandomAccessFile("lockeddir/x", "r"));
        t("append interplay", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "rw"); FileOutputStream o = new FileOutputStream(f, true)) { o.write(9); return x.length(); } });
        t("sym", () -> { try (RandomAccessFile x = new RandomAccessFile("lnk", "r")) { return x.length(); } });
        t("toString", () -> { try (RandomAccessFile x = new RandomAccessFile(f, "r")) { return x.toString().startsWith("java.io.RandomAccessFile@"); } });

        RandomAccessFile closed = new RandomAccessFile(f, "rw");
        closed.write(new byte[] {1, 2, 3});
        closed.close();
        t("closed write len0", () -> { closed.write(new byte[1], 0, 0); return 0; });
        t("closed write empty", () -> { closed.write(new byte[0]); return 0; });
        t("closed readFully len0", () -> { closed.readFully(new byte[0]); return 0; });
        t("closed skipBytes0", () -> closed.skipBytes(0));
        t("closed skipBytes neg", () -> closed.skipBytes(-1));
        t("closed skipBytes 1", () -> closed.skipBytes(1));
        t("closed read empty arr", () -> closed.read(new byte[0]));
        t("closed writeBytes empty", () -> { closed.writeBytes(""); return 0; });
        t("closed writeChars empty", () -> { closed.writeChars(""); return 0; });
        t("closed close", () -> { closed.close(); return 0; });
        t("closed read bounds", () -> closed.read(new byte[1], 2, 0));
        RandomAccessFile y = new RandomAccessFile(f, "r");
        t("read many", () -> { byte[] b = new byte[10]; return y.read(b, 0, 10) + " " + y.read(b, 0, 10) + " " + y.read(b, 5, 0); });
        t("readUnsignedShort eof partial", () -> { y.seek(2); return y.readUnsignedShort(); });
        t("pointer", () -> y.getFilePointer());
        t("readByte", () -> { y.seek(2); return y.readByte(); });
        t("readLong partial", () -> { y.seek(0); return y.readLong(); });
        t("pointer2", () -> y.getFilePointer());
        t("readFully off len", () -> { y.seek(0); byte[] b = new byte[5]; y.readFully(b, 1, 3); return Arrays.toString(b); });
        y.close();
        RandomAccessFile z = new RandomAccessFile(f, "rw");
        t("writeInt then len", () -> { z.seek(1); z.writeInt(-1); return z.length() + " " + z.getFilePointer(); });
        t("writeChars", () -> { z.setLength(0); z.writeChars("a\u20ac"); return z.length(); });
        t("writeBytes drops high", () -> { z.setLength(0); z.writeBytes("a\u0141\u20ac"); z.seek(0); byte[] b = new byte[3]; z.readFully(b); return Arrays.toString(b); });
        t("writeShort/Char hi bits", () -> { z.setLength(0); z.writeShort(0x12345); z.writeChar(0x1ABCD); z.seek(0); return Integer.toHexString(z.readUnsignedShort()) + " " + Integer.toHexString(z.readUnsignedShort()); });
        t("writeFloat nan", () -> { z.setLength(0); z.writeFloat(Float.NaN); z.writeDouble(Double.NaN); z.seek(0); return Integer.toHexString(z.readInt()) + " " + Long.toHexString(z.readLong()); });
        t("writeBoolean", () -> { z.setLength(0); z.writeBoolean(false); z.writeBoolean(true); z.write(5); z.seek(0); return z.readBoolean() + " " + z.readBoolean() + " " + z.readBoolean(); });
        t("readUTF malformed", () -> { z.setLength(0); z.writeShort(2); z.write(0xC0); z.write(0x41); z.seek(0); return z.readUTF(); });
        t("readUTF short", () -> { z.setLength(0); z.writeShort(5); z.write(0x41); z.seek(0); return z.readUTF(); });
        t("readUTF 3byte bad", () -> { z.setLength(0); z.writeShort(3); z.write(0xE2); z.write(0x82); z.write(0x41); z.seek(0); return z.readUTF(); });
        t("readUTF 4byte", () -> { z.setLength(0); z.writeShort(4); z.write(new byte[] {(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}); z.seek(0); return z.readUTF(); });
        t("skipBytes past the end", () -> { z.setLength(10); z.seek(1000); int n = z.skipBytes(1); return n + " " + z.getFilePointer(); });
        t("seek far then setLength", () -> { z.seek(3); z.setLength(3); long a = z.getFilePointer(); z.setLength(2); return a + " " + z.getFilePointer(); });
        t("readFully len 0 at the end", () -> { z.readFully(new byte[8], 8, 0); return "ok"; });
        t("readFully len 0 past the end", () -> { z.readFully(new byte[8], 9, 0); return "ok"; });
        z.close();
    }
}
