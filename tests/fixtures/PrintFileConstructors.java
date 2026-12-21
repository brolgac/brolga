import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * PrintStream and PrintWriter file and path constructors, covering charset selection, truncation,
 * buffering before close, missing folders, directories, invalid paths, unknown charsets and nulls.
 */
public class PrintFileConstructors {
    interface Action {
        Object run() throws Exception;
    }

    static void check(String label, Action action) {
        try {
            System.out.println(label + " -> " + action.run());
        } catch (NullPointerException e) {
            // OpenJDK synthesizes detail messages for dereferences, so compare only explicit ones.
            String msg = e.getMessage();
            String shown = (msg == null || msg.startsWith("Cannot invoke")) ? "<deref>" : msg;
            System.out.println(label + " !! " + e.getClass().getName() + ": " + shown);
        } catch (Exception e) {
            System.out.println(label + " !! " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static String readHex(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] bytes = in.readAllBytes();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < bytes.length; i++) {
                if (i > 0) {
                    sb.append(' ');
                }
                int b = bytes[i] & 0xff;
                sb.append(Character.forDigit(b >> 4, 16));
                sb.append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        }
    }

    public static void main(String[] args) throws Exception {
        new File("sub").mkdir();
        File missing = new File("no-such-dir/out.txt");
        File dir = new File("sub");

        check("PS(File) write and flush", () -> {
            File f = new File("ps-file.txt");
            long before;
            String cs;
            try (PrintStream ps = new PrintStream(f)) {
                ps.print("café");
                before = f.length();
                ps.println("!");
                cs = ps.charset().name();
            }
            return before + " " + f.length() + " " + cs + " " + readHex(f);
        });

        check("PS(File) truncates", () -> {
            File f = new File("ps-file.txt");
            try (PrintStream ps = new PrintStream(f)) {
                ps.print("ok");
            }
            return f.length() + " " + readHex(f);
        });

        check("PS(String) write", () -> {
            try (PrintStream ps = new PrintStream("ps-str.txt")) {
                ps.print("hi\n");
            }
            return readHex(new File("ps-str.txt"));
        });

        check("PS(File, String) ISO-8859-1", () -> {
            File f = new File("ps-file-csn.txt");
            try (PrintStream ps = new PrintStream(f, "ISO-8859-1")) {
                ps.print("café");
                return ps.charset().name();
            }
        });
        check("PS(File, String) bytes", () -> readHex(new File("ps-file-csn.txt")));

        check("PS(String, String) UTF-16BE", () -> {
            try (PrintStream ps = new PrintStream("ps-str-csn.txt", "UTF-16BE")) {
                ps.print("ab");
                return ps.charset().name();
            }
        });
        check("PS(String, String) bytes", () -> readHex(new File("ps-str-csn.txt")));

        check("PS(File, Charset) UTF-16LE", () -> {
            File f = new File("ps-file-cs.txt");
            try (PrintStream ps = new PrintStream(f, StandardCharsets.UTF_16LE)) {
                ps.print("ab");
                return ps.charset().name();
            }
        });
        check("PS(File, Charset) bytes", () -> readHex(new File("ps-file-cs.txt")));

        check("PS(String, Charset) US-ASCII", () -> {
            try (PrintStream ps = new PrintStream("ps-str-cs.txt", StandardCharsets.US_ASCII)) {
                ps.print("aé");
                return ps.charset().name();
            }
        });
        check("PS(String, Charset) bytes", () -> readHex(new File("ps-str-cs.txt")));

        check("PS(missing File)", () -> new PrintStream(missing));
        check("PS(missing String)", () -> new PrintStream(missing.getPath()));
        check("PS(missing File, bad cs)", () -> new PrintStream(missing, "no-such-cs"));
        check("PS(missing File, null cs)", () -> new PrintStream(missing, (String) null));
        check("PS(missing File, null Charset)", () -> new PrintStream(missing, (Charset) null));
        check("PS(missing File, UTF_8)", () -> new PrintStream(missing, StandardCharsets.UTF_8));
        check("PS(dir File)", () -> new PrintStream(dir));
        check("PS(empty String)", () -> new PrintStream(""));
        check("PS(nul String)", () -> new PrintStream("a\0b"));
        check("PS(valid, bad cs)", () -> {
            File f = new File("ps-not-created.txt");
            try {
                new PrintStream(f, "no-such-cs");
                return "unexpected";
            } catch (Exception e) {
                return e.getClass().getName() + ": " + e.getMessage() + " exists=" + f.exists();
            }
        });
        check("PS(valid, bad name)", () -> new PrintStream(new File("ps-not-created-2.txt"), "not a charset!"));
        check("PS(valid, empty cs)", () -> new PrintStream(new File("ps-not-created-3.txt"), ""));
        check("PS(valid, null Charset)", () -> {
            File f = new File("ps-not-created-4.txt");
            try {
                new PrintStream(f, (Charset) null);
                return "unexpected";
            } catch (Exception e) {
                return e.getClass().getName() + ": " + e.getMessage() + " exists=" + f.exists();
            }
        });
        check("PS(File null, String null)", () -> new PrintStream((File) null, (String) null));
        check("PS(File null, String bad)", () -> new PrintStream((File) null, "no-such-cs"));
        check("PS(File null, Charset null)", () -> new PrintStream((File) null, (Charset) null));
        check("PS(File null, Charset UTF_8)", () -> new PrintStream((File) null, StandardCharsets.UTF_8));
        check("PS(String null, String null)", () -> new PrintStream((String) null, (String) null));
        check("PS(String null, String bad)", () -> new PrintStream((String) null, "no-such-cs"));
        check("PS(String null, Charset null)", () -> new PrintStream((String) null, (Charset) null));
        check("PS(String null, Charset UTF_8)", () -> new PrintStream((String) null, StandardCharsets.UTF_8));
        check("PS(File null)", () -> new PrintStream((File) null));
        check("PS(String null)", () -> new PrintStream((String) null));

        check("PW(File) buffered", () -> {
            File f = new File("pw-file.txt");
            long before;
            try (PrintWriter pw = new PrintWriter(f)) {
                pw.print("café");
                before = f.length();
                pw.println("!");
            }
            return before + " " + f.length() + " " + readHex(f);
        });

        check("PW(File) truncates", () -> {
            File f = new File("pw-file.txt");
            try (PrintWriter pw = new PrintWriter(f)) {
                pw.print("ok");
            }
            return f.length() + " " + readHex(f);
        });

        check("PW(String) write", () -> {
            try (PrintWriter pw = new PrintWriter("pw-str.txt")) {
                pw.print("hi\n");
            }
            return readHex(new File("pw-str.txt"));
        });

        check("PW(File, String) ISO-8859-1", () -> {
            File f = new File("pw-file-csn.txt");
            try (PrintWriter pw = new PrintWriter(f, "ISO-8859-1")) {
                pw.print("café");
            }
            return readHex(f);
        });

        check("PW(String, String) UTF-16BE", () -> {
            try (PrintWriter pw = new PrintWriter("pw-str-csn.txt", "UTF-16BE")) {
                pw.print("ab");
            }
            return readHex(new File("pw-str-csn.txt"));
        });

        check("PW(File, Charset) UTF-16LE", () -> {
            File f = new File("pw-file-cs.txt");
            try (PrintWriter pw = new PrintWriter(f, StandardCharsets.UTF_16LE)) {
                pw.print("ab");
            }
            return readHex(f);
        });

        check("PW(String, Charset) US-ASCII", () -> {
            try (PrintWriter pw = new PrintWriter("pw-str-cs.txt", StandardCharsets.US_ASCII)) {
                pw.print("aé");
            }
            return readHex(new File("pw-str-cs.txt"));
        });

        check("PW(missing File)", () -> new PrintWriter(missing));
        check("PW(missing String)", () -> new PrintWriter(missing.getPath()));
        check("PW(missing File, bad cs)", () -> new PrintWriter(missing, "no-such-cs"));
        check("PW(missing File, null cs)", () -> new PrintWriter(missing, (String) null));
        check("PW(missing File, null Charset)", () -> new PrintWriter(missing, (Charset) null));
        check("PW(missing File, UTF_8)", () -> new PrintWriter(missing, StandardCharsets.UTF_8));
        check("PW(dir File)", () -> new PrintWriter(dir));
        check("PW(empty String)", () -> new PrintWriter(""));
        check("PW(nul String)", () -> new PrintWriter("a\0b"));
        check("PW(valid, bad cs)", () -> {
            File f = new File("pw-not-created.txt");
            try {
                new PrintWriter(f, "no-such-cs");
                return "unexpected";
            } catch (Exception e) {
                return e.getClass().getName() + ": " + e.getMessage() + " exists=" + f.exists();
            }
        });
        check("PW(valid, bad name)", () -> new PrintWriter(new File("pw-not-created-2.txt"), "not a charset!"));
        check("PW(valid, empty cs)", () -> new PrintWriter(new File("pw-not-created-3.txt"), ""));
        check("PW(valid, null Charset)", () -> {
            File f = new File("pw-not-created-4.txt");
            try {
                new PrintWriter(f, (Charset) null);
                return "unexpected";
            } catch (Exception e) {
                return e.getClass().getName() + ": " + e.getMessage() + " exists=" + f.exists();
            }
        });
        check("PW(File null, String null)", () -> new PrintWriter((File) null, (String) null));
        check("PW(File null, String bad)", () -> new PrintWriter((File) null, "no-such-cs"));
        check("PW(File null, Charset null)", () -> new PrintWriter((File) null, (Charset) null));
        check("PW(File null, Charset UTF_8)", () -> new PrintWriter((File) null, StandardCharsets.UTF_8));
        check("PW(String null, String null)", () -> new PrintWriter((String) null, (String) null));
        check("PW(String null, String bad)", () -> new PrintWriter((String) null, "no-such-cs"));
        check("PW(String null, Charset null)", () -> new PrintWriter((String) null, (Charset) null));
        check("PW(String null, Charset UTF_8)", () -> new PrintWriter((String) null, StandardCharsets.UTF_8));
        check("PW(File null)", () -> new PrintWriter((File) null));
        check("PW(String null)", () -> new PrintWriter((String) null));
    }
}
