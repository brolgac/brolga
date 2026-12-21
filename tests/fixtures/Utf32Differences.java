import java.nio.charset.Charset;

/**
 * Where UTF-32 differs from the JVM on purpose: a system property that names it does not select
 * it. Run with {@code -Dfile.encoding=UTF-32 -Dstdin.encoding=UTF-32} and the eight bytes of
 * {@code "A\n"} in UTF-32 on standard input. This fixture is not compared with the JVM; its
 * test pins the output here.
 */
public class Utf32Differences {
    public static void main(String[] args) {
        // The JVM makes UTF-32 the default charset, so it prints "UTF-32 UTF-32 4" here. The
        // API documentation leaves any value but UTF-8 and COMPAT unspecified. Here the default
        // stays UTF-8, as for any name outside the charsets a property can select.
        System.out.println(System.getProperty("file.encoding") + " " + Charset.defaultCharset() + " "
            + "A".getBytes().length);
        // The JVM's IO.readln decodes standard input as UTF-32 and returns "A", so it prints
        // "UTF-32 1 41". Here the bytes are read as UTF-8: seven characters before the newline.
        String line = IO.readln();
        StringBuilder units = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            units.append(' ').append(Integer.toHexString(line.charAt(i)));
        }
        System.out.println(System.getProperty("stdin.encoding") + " " + line.length() + units);
        // The charset itself is there by name all the same.
        System.out.println(Charset.forName(System.getProperty("file.encoding")) + " "
            + "A".getBytes(Charset.forName("UTF-32")).length);
    }
}
