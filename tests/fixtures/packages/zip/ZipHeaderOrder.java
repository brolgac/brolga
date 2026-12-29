import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** When a stream asks its subclass for an entry: before or after it refuses the header. */
public class ZipHeaderOrder extends ZipBytes {
    public static void main(String[] args) {
        Map<String, Consumer<E>> faults = new LinkedHashMap<>();
        faults.put("none", e -> { });
        faults.put("encrypted", e -> e.flags |= 1);
        faults.put("stored with a descriptor", e -> {
            e.method = 0;
            e.descriptor = true;
        });
        faults.put("both", e -> {
            e.method = 0;
            e.descriptor = true;
            e.flags |= 1;
        });
        faults.put("name", e -> e.rawName = new byte[] {'a', (byte) 0xff});
        faults.put("method 99", e -> e.method = 99);
        faults.forEach((what, fault) -> {
            for (boolean cut : new boolean[] {false, true}) {
                for (boolean refuses : new boolean[] {false, true}) {
                    E e = new E();
                    e.localExtra = new byte[] {9, 9, 4, 0, 1, 2, 3, 4};
                    fault.accept(e);
                    byte[] all = zip(e);
                    int name = (all[26] & 0xff) | (all[27] & 0xff) << 8;
                    byte[] bytes = cut ? Arrays.copyOf(all, 30 + name + 3) : all;
                    var seen = new StringBuilder();
                    InputStream source = new ByteArrayInputStream(bytes);
                    var in = new ZipInputStream(source) {
                        @Override
                        protected ZipEntry createZipEntry(String entry) {
                            seen.append(" asked for ").append(entry.length()).append(" characters;");
                            if (refuses) {
                                throw new IllegalStateException("refused");
                            }
                            return new ZipEntry(entry) {
                                @Override
                                public void setExtra(byte[] extra) {
                                    seen.append(" setExtra;");
                                    super.setExtra(extra);
                                }
                            };
                        }
                    };
                    String outcome;
                    try {
                        outcome = "entry, method " + in.getNextEntry().getMethod();
                    } catch (Throwable thrown) {
                        outcome = thrown.toString();
                    }
                    System.out.println(what + (cut ? ", cut in the extra field" : "")
                            + (refuses ? ", refusing" : "") + ":" + seen + " " + outcome);
                }
            }
        });
    }
}
