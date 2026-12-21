import java.io.*;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/**
 * Text through the default charset and the other {@code StandardCharsets} constants, with no
 * UTF-32 constant read and no charset looked up by name. Such a program links no UTF-32 code.
 */
public class Utf32Unnamed {
    public static void main(String[] args) throws Exception {
        String text = "héllo 😀";
        Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.UTF_16, StandardCharsets.UTF_16BE,
            StandardCharsets.UTF_16LE, StandardCharsets.ISO_8859_1, StandardCharsets.US_ASCII, Charset.defaultCharset()};
        for (Charset charset : charsets) {
            byte[] encoded = text.getBytes(charset);
            ByteBuffer buffer = charset.newEncoder().onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE).encode(CharBuffer.wrap(text));
            CharBuffer decoded = charset.newDecoder().decode(ByteBuffer.wrap(encoded));
            ByteArrayOutputStream sink = new ByteArrayOutputStream();
            try (Writer writer = new OutputStreamWriter(sink, charset)) {
                writer.write(text);
            }
            PrintStream print = new PrintStream(sink, true, charset);
            print.print(text);
            print.close();
            Reader reader = new InputStreamReader(new ByteArrayInputStream(sink.toByteArray()), charset);
            StringBuilder read = new StringBuilder();
            for (int step = 0; ; step++) {
                if (step == 1000) {
                    throw new IllegalStateException("the reader does not end");
                }
                int c = reader.read();
                if (c < 0) {
                    break;
                }
                read.append((char) c);
            }
            System.out.println(charset + " " + encoded.length + " " + buffer.remaining() + " "
                + new String(encoded, charset).equals(decoded.toString()) + " " + read.length() + " "
                + new Scanner(new ByteArrayInputStream(encoded), charset).next() + " contains " + charset.contains(charset)
                + " " + charset.aliases().size() + " " + charset.compareTo(StandardCharsets.UTF_8));
        }
        byte[] plain = text.getBytes();
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        try (Writer writer = new OutputStreamWriter(sink)) {
            writer.write(text);
        }
        PrintStream print = new PrintStream(sink);
        print.print(text);
        print.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(sink.toByteArray())));
        System.out.println(plain.length + " " + new String(plain).equals(text) + " " + sink.size() + " "
            + reader.readLine().length() + " " + new Scanner(new ByteArrayInputStream(plain)).next() + " "
            + sink.toString().length());
        Path file = Files.createTempFile("unnamed", ".txt");
        try {
            Files.writeString(file, text);
            try (PrintWriter writer = new PrintWriter(new FileWriter(file.toFile(), true))) {
                writer.println("!");
            }
            System.out.println(Files.readString(file).length() + " " + Files.readAllLines(file).size() + " "
                + Files.size(file));
        } finally {
            Files.delete(file);
        }
        Properties table = new Properties();
        table.setProperty("k", text);
        sink = new ByteArrayOutputStream();
        table.store(sink, null);
        table.storeToXML(sink, null);
        table.storeToXML(sink, null, StandardCharsets.UTF_16BE);
        System.out.println(sink.size() > 0);
        IO.println(String.format("%s %c", text, 0x1f600).length());
        System.out.println(new BufferedReader(new InputStreamReader(System.in)).readLine() + " " + IO.readln());
    }
}
