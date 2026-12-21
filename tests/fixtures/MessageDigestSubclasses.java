import java.io.*;
import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;

/** A program's own MessageDigest: which engine methods run, with what, and what the digest streams do with it. */
public class MessageDigestSubclasses {
    static class Plain extends MessageDigest {
        final List<String> log = new ArrayList<>(); int length; int size;
        Plain(int length, int size) { super("own"); this.length = length; this.size = size; }
        @Override protected int engineGetDigestLength() { return length; }
        @Override protected void engineUpdate(byte b) { log.add("one " + b); }
        @Override protected void engineUpdate(byte[] b, int off, int len) { log.add("many len " + len + " first " + (len > 0 && off >= 0 && off < b.length ? b[off] : "-")); }
        @Override protected byte[] engineDigest() { log.add("digest"); return new byte[size]; }
        @Override protected void engineReset() { log.add("reset"); }
    }
    static class Copyable extends Plain implements Cloneable { Copyable(int l, int s) { super(l, s); } }
    static class Refuses extends Plain implements Cloneable { Refuses() { super(0, 7); } @Override public Object clone() throws CloneNotSupportedException { throw new CloneNotSupportedException("no"); } }
    interface Body { Object run() throws Exception; }
    static void show(String name, Body body) {
        String r; try { r = String.valueOf(body.run()); } catch (NullPointerException e) { r = "NullPointerException"; } catch (Throwable t) { r = t.getClass().getName() + ": " + t.getMessage(); }
        System.out.println(name + " -> " + r.replace("\n", "\\n"));
    }
    static int total(List<String> log) { int n = 0; for (String s : log) if (s.startsWith("many")) n += Integer.parseInt(s.split(" ")[2]); return n; }
    public static void main(String[] args) {
        for (int size : new int[] {0, 1, 5, 4096, 4097, 10000}) for (String kind : new String[] {"heap", "readonly", "slice"}) {
            byte[] data = new byte[size + 2]; for (int i = 0; i < data.length; i++) data[i] = (byte) i;
            ByteBuffer b = kind.equals("readonly") ? ByteBuffer.wrap(data).asReadOnlyBuffer() : kind.equals("slice") ? ByteBuffer.wrap(data).slice(1, size + 1) : ByteBuffer.wrap(data);
            b.position(1); int limit = b.limit();
            show("buffer " + kind + " " + size, () -> { Plain p = new Plain(0, 3); p.update(b); return total(p.log) + " pos=limit " + (b.position() == limit) + " limit kept " + (b.limit() == limit) + " first " + (p.log.isEmpty() ? "none" : p.log.get(0).replaceAll("len \\d+", "")) + " " + p.toString(); });
        }
        show("buffer null", () -> { new Plain(0, 3).update((ByteBuffer) null); return "none"; });
        show("readonly callback chunks", () -> { Plain p = new Plain(0, 3); ByteBuffer b = ByteBuffer.wrap(new byte[9000]).asReadOnlyBuffer(); p.update(b); return p.log + " pos=limit " + (b.position() == b.limit()); });
        show("nested readonly growth", () -> {
            class Nested extends Plain {
                int calls;
                Nested() { super(0, 3); }
                @Override protected void engineUpdate(byte[] a, int off, int len) {
                    if (++calls == 1) update(ByteBuffer.wrap(new byte[13]).asReadOnlyBuffer());
                }
            }
            Nested p = new Nested();
            ByteBuffer outer = ByteBuffer.wrap(new byte[4]).asReadOnlyBuffer();
            outer.position(1);
            p.update(outer);
            return outer.position() + " " + p.calls;
        });
        show("clone keeps copied bytes", () -> {
            class Kept extends Plain implements Cloneable {
                byte[] first;
                Kept() { super(0, 3); }
                @Override protected void engineUpdate(byte[] a, int off, int len) {
                    if (first == null) first = a;
                }
            }
            Kept original = new Kept();
            byte[] five = new byte[16]; Arrays.fill(five, (byte) 5);
            original.update(ByteBuffer.wrap(five).asReadOnlyBuffer());
            Kept copy = (Kept) original.clone();
            byte[] eight = new byte[2]; Arrays.fill(eight, (byte) 8);
            copy.update(ByteBuffer.wrap(eight).asReadOnlyBuffer());
            return original.first[0];
        });
        for (boolean readOnly : new boolean[] {false, true}) {
            show("callback limit " + readOnly, () -> {
                class Changed extends Plain {
                    ByteBuffer source; int calls;
                    Changed() { super(0, 3); }
                    @Override protected void engineUpdate(byte[] a, int off, int len) {
                        calls++;
                        if (calls == 1) source.limit(source.position());
                    }
                }
                Changed p = new Changed();
                ByteBuffer b = ByteBuffer.wrap(new byte[9000]);
                p.source = readOnly ? b.asReadOnlyBuffer() : b;
                try { p.update(p.source); return "ok " + p.calls; }
                catch (RuntimeException e) { return e.getClass().getName() + " calls=" + p.calls + " pos=" + p.source.position(); }
            });
        }
        show("length given", () -> new Plain(9, 3).getDigestLength());
        show("length 0, not cloneable", () -> { Plain p = new Plain(0, 3); return p.getDigestLength() + " " + p.log; });
        show("length 0, cloneable", () -> { Plain p = new Copyable(0, 3); return p.getDigestLength() + " " + p.log; });
        show("length 0, clone refused", () -> { Plain p = new Refuses(); return p.getDigestLength() + " " + p.log; });
        show("clone not cloneable", () -> new Plain(0, 3).clone());
        show("clone keeps state", () -> { Plain p = new Copyable(0, 3); p.update((byte) 1); return p.clone().toString() + p; });
        show("states", () -> { Plain p = new Plain(0, 3); String s = p.toString(); p.update(new byte[0]); s += p; p.reset(); s += p; p.update((byte) 1); s += p; p.digest(); s += p; p.update(new byte[4], 1, 2); s += p; p.digest(new byte[3], 0, 3); return s + p + p.log; });
        show("state after short digest", () -> { Plain p = new Plain(0, 3); p.update((byte) 1); String s; try { p.digest(new byte[3], 0, 2); s = "?"; } catch (DigestException e) { s = e.getMessage(); } return s + p; });
        for (int[] c : new int[][] {{3, 0, 2}, {3, 1, 3}, {3, 1, 2}, {3, -1, 3}, {3, -1, 2}, {2, 0, 2}, {5, 2, 3}, {3, 4, 0}, {3, 0, -1}})
            show("digest into " + Arrays.toString(c), () -> { byte[] out = new byte[c[0]]; return new Plain(0, 3).digest(out, c[1], c[2]); });
        for (int[] c : new int[][] {{3, 0, 2}, {2, 0, 5}, {3, 1, 3}, {4, 1, 3}})
            show("spi digest into " + Arrays.toString(c), () -> { Plain p = new Plain(0, 3) { @Override public String toString() { try { return engineDigest(new byte[c[0]], c[1], c[2]) + ""; } catch (DigestException e) { return e.getMessage() + log; } } }; return p.toString() + p.log; });
        show("digest into null", () -> new Plain(0, 3).digest(null, 0, 3));
        for (int[] c : new int[][] {{3, 0, 4}, {3, 2, 2}, {3, -1, 2}, {3, 0, -1}, {3, 3, 0}, {3, 4, 0}})
            show("update range " + Arrays.toString(c), () -> { Plain p = new Plain(0, 3); p.update(new byte[c[0]], c[1], c[2]); return p.log; });
        show("update null range", () -> { new Plain(0, 3).update(null, 0, 0); return "none"; });
        show("update null", () -> { new Plain(0, 3).update((byte[]) null); return "none"; });
        show("digest(byte[]) calls", () -> { Plain p = new Plain(0, 3); p.digest(new byte[] {4, 5}); return p.log; });
        byte[][] v = {null, {}, {1}, {1, 2}, {1, 3}, {1, 2, 3}, {0}, {0, 0}, {1, 1}};
        StringBuilder eq = new StringBuilder(); for (byte[] a : v) for (byte[] b : v) eq.append(MessageDigest.isEqual(a, b == null ? null : b.clone()) ? 1 : 0);
        show("isEqual", () -> eq);
        show("input stream constructor", () -> { List<String> l = new ArrayList<>(); new DigestInputStream(new ByteArrayInputStream(new byte[3]), new Plain(0, 3)) { @Override public void setMessageDigest(MessageDigest d) { System.out.println("set called"); super.setMessageDigest(d); } }; return l; });
        show("output stream constructor", () -> { new DigestOutputStream(new ByteArrayOutputStream(), new Plain(0, 3)) { @Override public void setMessageDigest(MessageDigest d) { System.out.println("set called"); super.setMessageDigest(d); } }; return "done"; });
        show("stream with null digest", () -> { InputStream in = new DigestInputStream(new ByteArrayInputStream(new byte[3]), null); return in.read(); });
        show("stream end", () -> { Plain p = new Plain(0, 3); DigestInputStream in = new DigestInputStream(new ByteArrayInputStream(new byte[3]), p); byte[] b = new byte[8]; String s = in.read(b, 0, 0) + " " + in.read() + " " + in.read(b, 2, 6) + " " + in.read(b, 0, 8) + " " + in.read(); in.on(false); return s + p.log + in; });
        show("skip", () -> { Plain p = new Plain(0, 3); DigestInputStream in = new DigestInputStream(new ByteArrayInputStream(new byte[9]), p); return in.skip(4) + " " + p.log; });
        show("out failing", () -> { Plain p = new Plain(0, 3); OutputStream o = new DigestOutputStream(new OutputStream() { @Override public void write(int b) throws IOException { throw new IOException("full"); } }, p); try { o.write(1); } catch (IOException e) { return e.getMessage() + p.log; } return "?"; });
    }
}
