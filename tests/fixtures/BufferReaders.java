import java.util.function.Consumer;

/**
 * Whether a call that reads a StringBuffer argument waits while another thread holds the
 * buffer's monitor. Most go through a synchronized method of the buffer and wait;
 * {@code compareTo} locks only the receiver.
 */
public class BufferReaders {
    static volatile boolean held, done;

    static void test(String name, Consumer<StringBuffer> call) throws InterruptedException {
        StringBuffer sb = new StringBuffer("abc");
        held = false;
        done = false;
        boolean[] waited = new boolean[1];
        Thread h = Thread.ofVirtual().start(() -> {
            synchronized (sb) {
                held = true;
                for (int i = 0; i < 200; i++) Thread.yield();
                waited[0] = !done;
            }
        });
        while (!held) Thread.yield();
        Thread t = Thread.ofVirtual().start(() -> {
            try {
                call.accept(sb);
            } finally {
                done = true;
            }
        });
        h.join();
        t.join();
        System.out.println(name + ": " + (waited[0] ? "waits" : "goes ahead"));
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                test("new String(StringBuffer)", sb -> new String(sb));
                test("String.valueOf(Object)", sb -> String.valueOf((Object) sb));
                test("String.contentEquals(StringBuffer)", sb -> "abc".contentEquals(sb));
                test("String.contentEquals(CharSequence)", sb -> "abc".contentEquals((CharSequence) sb));
                test("StringBuilder.append(StringBuffer)", sb -> new StringBuilder().append(sb));
                test("StringBuilder.append(CharSequence)", sb -> new StringBuilder().append((CharSequence) sb));
                test("StringBuilder.append(Object)", sb -> new StringBuilder().append((Object) sb));
                test("StringBuilder.insert(int,CharSequence)", sb -> new StringBuilder().insert(0, (CharSequence) sb));
                test("new StringBuilder(CharSequence)", sb -> new StringBuilder(sb));
                test("StringBuffer.append(StringBuffer)", sb -> new StringBuffer().append(sb));
                test("StringBuffer.append(CharSequence)", sb -> new StringBuffer().append((CharSequence) sb));
                test("StringBuffer.compareTo(StringBuffer)", sb -> new StringBuffer("x").compareTo(sb));
                test("new StringBuffer(CharSequence)", sb -> new StringBuffer((CharSequence) sb));
                test("String.join", sb -> String.join(",", sb, sb));
                test("CharSequence.compare", sb -> CharSequence.compare("abc", sb));
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
