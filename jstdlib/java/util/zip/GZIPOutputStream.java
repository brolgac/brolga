package java.util.zip;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Writes a gzip file of one member (RFC 1952): a header, the data from a raw compressor, and a
 * trailer with the CRC-32 and the length of the data.
 */
public class GZIPOutputStream extends DeflaterOutputStream {
    private static final int DEFLATE = 8;
    private static final int UNKNOWN_SYSTEM = 255;
    private static final int TRAILER = 8;

    protected CRC32 crc = new CRC32();

    public GZIPOutputStream(OutputStream out, int size, boolean syncFlush) throws IOException {
        super(out, new Deflater(Deflater.DEFAULT_COMPRESSION, true), size, syncFlush);
        ownsDeflater = true;
        // Magic number, method, no flags, no time, no extra flags, system.
        out.write(new byte[] {
            (byte) GZIPInputStream.GZIP_MAGIC, (byte) (GZIPInputStream.GZIP_MAGIC >> 8), DEFLATE,
            0, 0, 0, 0, 0, 0, (byte) UNKNOWN_SYSTEM});
    }

    public GZIPOutputStream(OutputStream out, int size) throws IOException {
        this(out, size, false);
    }

    public GZIPOutputStream(OutputStream out, boolean syncFlush) throws IOException {
        this(out, DEFAULT_SIZE, syncFlush);
    }

    public GZIPOutputStream(OutputStream out) throws IOException {
        this(out, DEFAULT_SIZE, false);
    }

    @Override
    public synchronized void write(byte[] buf, int off, int len) throws IOException {
        super.write(buf, off, len);
        // only what was written without a failure
        crc.update(buf, off, len);
    }

    /**
     * Writes the rest of the compressed data and the trailer, and leaves the other stream open and
     * unflushed. Nothing is written when the compressor is already finished: after an earlier
     * call, or by the program (fixture GzipOtherFinish).
     */
    @Override
    public void finish() throws IOException {
        streamBarrier();
        if (def.finished()) {
            return;
        }
        def.streamFinishes();
        def.finish();
        try {
            int last = writeAllButLast();
            // One write when both fit into buf, else two (fixture DeflaterStreams).
            if (last <= buf.length - TRAILER) {
                putTrailer(buf, last);
                out.write(buf, 0, last + TRAILER);
            } else {
                if (last > 0) {
                    out.write(buf, 0, last);
                }
                byte[] trailer = new byte[TRAILER];
                putTrailer(trailer, 0);
                out.write(trailer);
            }
        } catch (IOException e) {
            endOwnDeflater();
            throw e;
        }
    }

    /**
     * Runs the compressor until it is finished and writes what each step made, except the last
     * step's bytes: those stay in buf, and their number is returned.
     */
    private int writeAllButLast() throws IOException {
        while (true) {
            refuseDeadInput();
            int count = compress();
            if (def.finished()) {
                return count;
            }
            if (count > 0) {
                out.write(buf, 0, count);
            }
        }
    }

    /** One step of the compressor into buf. */
    private int compress() {
        Deflater compressor = def;
        if (compressor.getClass() == Deflater.class) {
            synchronized (streamLock) { return compressor.deflate(buf, 0, buf.length); }
        }
        return compressor.deflate(buf, 0, buf.length);
    }

    private void putTrailer(byte[] to, int at) {
        ByteBuffer.wrap(to, at, TRAILER)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt((int) crc.getValue())
                .putInt((int) def.getBytesRead());
    }
}
