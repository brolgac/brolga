import java.io.*;
import java.util.zip.*;

/** finish() of a GZIPOutputStream whose Deflater the program finished or drained itself. */
public class GzipOtherFinish {
    static class Own extends GZIPOutputStream {
        Own(OutputStream o) throws IOException { super(o); }
        Deflater deflater() { return def; }
        void step() throws IOException { deflate(); }
    }
    public static void main(String[] args) throws Exception {
        for (int how = 0; how < 4; how++) {
            var bytes = new ByteArrayOutputStream();
            var out = new Own(bytes);
            out.write(new byte[100]);
            if (how > 0) out.deflater().finish();
            if (how > 1) while (!out.deflater().finished()) out.step();
            int before = bytes.size();
            out.finish();
            int after = bytes.size();
            if (how == 3) out.finish();
            out.close();
            System.out.print("how " + how + ": trailer written " + (after - before >= 8) + ", more at close " + (bytes.size() - after) + ", ");
            try {
                System.out.println("read " + new GZIPInputStream(new ByteArrayInputStream(bytes.toByteArray())).readAllBytes().length);
            } catch (IOException e) {
                System.out.println(e);
            }
        }
    }
}
