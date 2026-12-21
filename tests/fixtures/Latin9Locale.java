import java.io.*;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.util.*;

/**
 * Text and file names in a locale whose codeset is ISO-8859-15: what the standard streams
 * write, what a file name keeps, and what a name that has no byte is refused with.
 */
public class Latin9Locale {
    public static void main(String[] args) throws Exception {
        System.out.println("native.encoding=" + System.getProperty("native.encoding"));
        System.out.println("stdout.encoding=" + System.getProperty("stdout.encoding"));
        System.out.println("stderr.encoding=" + System.getProperty("stderr.encoding"));
        System.out.println("out.charset=" + System.out.charset() + " err.charset=" + System.err.charset());
        System.out.println("euro €, currency ¤, Latin-1 éÿ, Latin-9 ŒœŠšŸŽž, CJK 中, emoji 😀, lone \ud800.");
        System.err.println("stderr € ¤ é");
        System.out.printf("%s %c %d%n", "€", 'Š', 7);
        System.out.flush();

        String text = "\u20ac\u00a4\u00e9\u0152\u0178\u4e2d\ud83d\ude00\ud800.";
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        PrintStream captured = new PrintStream(raw, true, System.out.charset());
        captured.print(text);
        StringBuilder bytes = new StringBuilder();
        for (byte b : raw.toByteArray()) {
            bytes.append(String.format("%02x ", b & 0xff));
        }
        System.out.println("stream bytes " + bytes);

        Path dir = Files.createTempDirectory("latin9");
        try {
            String[] names = {"€.txt", "café.txt", "Œuvre.txt", "plain.txt"};
            for (String name : names) {
                Files.writeString(dir.resolve(name), name);
            }
            List<String> listed = new ArrayList<>();
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
                for (Path entry : entries) {
                    listed.add(hex(entry.getFileName().toString()));
                }
            }
            Collections.sort(listed);
            System.out.println("listed " + listed);
            for (String name : new String[] {"¤.txt", "中.txt", "x😀.txt", "€¤.txt"}) {
                try {
                    System.out.println(hex(name) + " " + Files.exists(dir.resolve(name)));
                } catch (InvalidPathException e) {
                    System.out.println(hex(name) + " refused");
                }
            }
            System.out.println("read " + hex(Files.readString(dir.resolve("€.txt"))));
            System.out.println("file " + new File(dir.toFile(), "Œuvre.txt").exists());
        } finally {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
                for (Path entry : entries) {
                    Files.delete(entry);
                }
            }
            Files.delete(dir);
        }

        byte[] sample = new byte[256];
        for (int i = 0; i < 256; i++) {
            sample[i] = (byte) i;
        }
        Charset locale = Charset.forName(System.getProperty("native.encoding"));
        System.out.println("locale charset " + locale + " " + locale.equals(System.out.charset()));
        System.out.println("decoded " + hex(new String(sample, locale)).length());
    }

    static String hex(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            out.append(Integer.toHexString(s.charAt(i))).append(' ');
        }
        return out.toString().trim();
    }
}
