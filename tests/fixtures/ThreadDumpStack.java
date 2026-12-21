import java.io.*;

/**
 * Thread.dumpStack prints an Exception's stack trace, from dumpStack's own frame down, to System.err.
 * The library frame's line number is masked, since our Thread.java is not the JDK's.
 */
public class ThreadDumpStack {
    static String capture() {
        PrintStream saved = System.err;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setErr(new PrintStream(bytes, true));
        try {
            outer();
        } finally {
            System.setErr(saved);
        }
        return bytes.toString();
    }

    static void outer() {
        inner();
    }

    static void inner() {
        Thread.dumpStack();
    }

    public static void main(String[] args) {
        String[] lines = capture().split("\n");
        System.out.println("first line: " + lines[0]);
        for (int i = 1; i < lines.length; i++) {
            String frame = lines[i];
            if (frame.startsWith("\tat java.base/")) {
                frame = frame.replaceAll(":\\d+\\)$", ":LINE)");
            }
            System.out.println("frame " + i + ": " + frame.replace("\t", "TAB "));
        }
    }
}
