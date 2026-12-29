import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** Two faults in one header: which of them is reported. */
public class ZipFaultPairs extends ZipBytes {
    private static final byte[] NOT_UTF_8 = {'a', (byte) 0xff};

    public static void main(String[] args) {
        Map<String, Consumer<E>> central = new LinkedHashMap<>();
        central.put("encrypted", e -> e.flags |= 1);
        central.put("method 99", e -> e.method = 99);
        central.put("name", e -> e.rawName = NOT_UTF_8);
        central.put("comment", e -> e.comment = NOT_UTF_8);
        central.put("extra too long", e -> e.centralExtra = new byte[] {9, 9, 40, 0});
        central.put("no zip64 field", e -> e.sizeC = IN_ZIP64);
        central.put("negative size", e -> {
            e.sizeC = IN_ZIP64;
            e.centralExtra = zip64(-1);
        });
        central.put("over 65535", e -> {
            e.name = "n".repeat(40_000);
            e.comment = "c".repeat(30_000).getBytes(StandardCharsets.UTF_8);
        });
        pairs("central", central, e -> {
            try (var zip = new ZipFile(file(zip(e)))) {
                return "opened, " + zip.size();
            }
        });

        Map<String, Consumer<E>> local = new LinkedHashMap<>();
        local.put("encrypted", e -> e.flags |= 1);
        local.put("method 99", e -> e.method = 99);
        local.put("name", e -> e.rawName = NOT_UTF_8);
        local.put("stored with a descriptor", e -> {
            e.method = 0;
            e.descriptor = true;
        });
        local.put("extra too long", e -> e.localExtra = new byte[] {9, 9, 40, 0});
        pairs("local", local, e -> {
            var in = new ZipInputStream(new ByteArrayInputStream(zip(e)));
            ZipEntry entry = in.getNextEntry();
            return "read " + entry.getMethod() + " " + in.readAllBytes().length;
        });

        var entry = new ZipEntry("a");
        message("name", () -> new ZipEntry((String) null));
        message("entry", () -> new ZipEntry((ZipEntry) null));
        message("last modified", () -> entry.setLastModifiedTime(null));
        message("last access", () -> entry.setLastAccessTime(null));
        message("creation", () -> entry.setCreationTime((FileTime) null));
    }

    private interface Open {
        Object open(E e) throws Throwable;
    }

    private static void pairs(String where, Map<String, Consumer<E>> faults, Open open) {
        faults.forEach((first, one) -> faults.forEach((second, two) -> {
            E e = new E();
            one.accept(e);
            two.accept(e);
            say(where + ", " + first + " + " + second, () -> open.open(e));
        }));
    }

    private static void message(String what, Run run) {
        try {
            System.out.println(what + " -> " + run.run());
        } catch (Throwable e) {
            System.out.println(what + " -> " + e);
        }
    }
}
