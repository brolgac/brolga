/**
 * A thread appends to a StringBuffer from an argument whose callback yields halfway, while
 * another thread reads the buffer and appends to it. On the JVM the other thread waits for the
 * buffer's monitor, so it sees only whole appends, and the output depends only on that wait.
 */
public class BufferAppendYields {
    static volatile boolean inside;

    /** A sequence whose charAt at index 1 yields for a while, inside the append that reads it. */
    static final class Slow implements CharSequence {
        final String text;
        final StringBuffer target;

        Slow(String text, StringBuffer target) {
            this.text = text;
            this.target = target;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int i) {
            if (i == 1) {
                pause(target);
            }
            return text.charAt(i);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return text.subSequence(start, end);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** An object whose toString yields, for append(Object) and insert(int, Object). */
    static final class SlowText {
        final StringBuffer target;

        SlowText(StringBuffer target) {
            this.target = target;
        }

        @Override
        public String toString() {
            pause(target);
            return "obj";
        }
    }

    static void pause(StringBuffer target) {
        inside = true;
        for (int k = 0; k < 100; k++) {
            Thread.yield();
        }
        System.out.println("  callback holds the buffer: " + Thread.holdsLock(target));
    }

    interface Write {
        void run(StringBuffer sb);
    }

    static void race(String name, Write write) throws InterruptedException {
        System.out.println(name);
        StringBuffer sb = new StringBuffer("abc");
        inside = false;
        Thread writer = Thread.ofVirtual().start(() -> write.run(sb));
        while (!inside) {
            Thread.yield();
        }
        Thread other = Thread.ofVirtual().start(() -> {
            int length = sb.length();
            String seen = sb.toString();
            sb.append("123");
            System.out.println("  other saw " + length + " " + seen);
        });
        writer.join();
        other.join();
        System.out.println("  final " + sb);
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                race("append(CharSequence)", sb -> sb.append(new Slow("xyz", sb)));
                race("append(CharSequence, int, int)", sb -> sb.append(new Slow("wxyz", sb), 1, 4));
                race("insert(int, CharSequence)", sb -> sb.insert(1, new Slow("xyz", sb)));
                race("append(Object)", sb -> sb.append(new SlowText(sb)));
                race("insert(int, Object)", sb -> sb.insert(0, new SlowText(sb)));
                race("repeat(CharSequence, int)", sb -> sb.repeat(new Slow("xy", sb), 2));
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
