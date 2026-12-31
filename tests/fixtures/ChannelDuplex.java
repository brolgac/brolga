import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.*;

public class ChannelDuplex implements ByteChannel, ScatteringByteChannel, GatheringByteChannel {
    private final ByteBuffer queue = ByteBuffer.allocate(16);
    private boolean open = true;

    public boolean isOpen() { return open; }
    public void close() { open = false; }

    public int write(ByteBuffer source) throws IOException {
        if (!open) throw new ClosedChannelException();
        int n = source.remaining();
        queue.put(source);
        return n;
    }

    public int read(ByteBuffer dest) throws IOException {
        if (!open) throw new ClosedChannelException();
        queue.flip();
        int n = Math.min(dest.remaining(), queue.remaining());
        for (int i = 0; i < n; ++i) dest.put(queue.get());
        queue.compact();
        return n;
    }

    public long read(ByteBuffer[] group, int start, int length) throws IOException {
        long count = 0;
        for (int i = 0; i < length; ++i) count += read(group[start + i]);
        return count;
    }

    public long write(ByteBuffer[] group, int start, int length) throws IOException {
        long count = 0;
        for (int i = 0; i < length; ++i) count += write(group[start + i]);
        return count;
    }

    public long read(ByteBuffer[] group) throws IOException { return read(group, 0, group.length); }
    public long write(ByteBuffer[] group) throws IOException { return write(group, 0, group.length); }

    public static void main(String[] args) throws IOException {
        ChannelDuplex pipe = new ChannelDuplex();
        ByteChannel both = pipe;
        GatheringByteChannel out = pipe;
        ScatteringByteChannel in = pipe;
        WritableByteChannel single = both;
        System.out.println(both.isOpen());
        System.out.println(single.write(ByteBuffer.wrap(new byte[]{1})));
        System.out.println(out.write(new ByteBuffer[]{ByteBuffer.wrap(new byte[]{2, 3})}));
        System.out.println(out.write(new ByteBuffer[]{null, ByteBuffer.wrap(new byte[]{4})}, 1, 1));
        ByteBuffer bytes = ByteBuffer.allocate(4);
        System.out.println(both.read(bytes.limit(1)));
        System.out.println(in.read(new ByteBuffer[]{bytes.limit(3)}));
        System.out.println(in.read(new ByteBuffer[]{null, bytes.limit(4)}, 1, 1));
        System.out.println(bytes.getInt(0));
        in.close();
        System.out.println(out.isOpen());
        try { both.write(bytes); } catch (IOException ex) { System.out.println(ex); }
        try { throw new ReadPendingException(); } catch (IllegalStateException ex) { System.out.println(ex); }
        try { throw new WritePendingException(); } catch (IllegalStateException ex) { System.out.println(ex); }
    }
}
