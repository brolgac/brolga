import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/** Base64.Encoder.wrap and Decoder.wrap: results, errors and what the stream below sees. */
public class Base64Streams {
    static final StringBuilder LOG = new StringBuilder();

    interface Act {
        void run() throws Exception;
    }

    static void t(String label, Act act) {
        LOG.setLength(0);
        LOG.append(label).append(':');
        try {
            act.run();
        } catch (Throwable e) {
            failed(e);
        }
        System.out.println(LOG);
    }

    static void failed(Throwable e) {
        LOG.append(" !").append(e.getClass().getName());
        if (!(e instanceof NullPointerException)) {
            LOG.append(' ').append(e.getMessage());
        }
        for (Throwable s : e.getSuppressed()) {
            LOG.append(" suppressed ").append(s.getMessage());
        }
    }

    static void attempt(Act act) {
        try {
            act.run();
        } catch (Throwable e) {
            failed(e);
        }
    }

    static String show(byte[] b, int off, int len) {
        String s = new String(b, off, len, StandardCharsets.ISO_8859_1).replace("\r", "\\r").replace("\n", "\\n");
        return s.length() > 80 ? s.substring(0, 30) + "..." + s.substring(s.length() - 30) : s;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    static byte[] bytes(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (i * 7 + i / 251 + 1);
        return b;
    }

    /** Logs every call, and fails the write, flush or close it is told to. */
    static class Sink extends OutputStream {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        int writes;
        int failWrite;
        boolean failFlush;
        boolean failClose;
        boolean quiet;

        void log(String s) {
            if (!quiet) LOG.append(" <").append(s).append('>');
        }

        void count() throws IOException {
            if (++writes == failWrite) {
                log("throws");
                throw new IOException("write " + writes);
            }
        }

        @Override
        public void write(int b) throws IOException {
            log("int " + b);
            count();
            data.write(b);
        }

        @Override
        public void write(byte[] b) throws IOException {
            log("all " + b.length + " " + show(b, 0, b.length));
            count();
            data.write(b, 0, b.length);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            log("at " + off + " " + len + " of " + b.length + " " + show(b, off, len));
            count();
            data.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            log("flush");
            if (failFlush) {
                failFlush = false;
                throw new IOException("flush");
            }
        }

        @Override
        public void close() throws IOException {
            log("close");
            if (failClose) {
                failClose = false;
                throw new IOException("close");
            }
        }

        String text() {
            byte[] d = data.toByteArray();
            return show(d, 0, d.length);
        }
    }

    static final byte[] STARS = {'*', '*'};

    static final Base64.Encoder[] ENCODERS = {
        Base64.getEncoder(),
        Base64.getEncoder().withoutPadding(),
        Base64.getUrlEncoder(),
        Base64.getUrlEncoder().withoutPadding(),
        Base64.getMimeEncoder(),
        Base64.getMimeEncoder().withoutPadding(),
        Base64.getMimeEncoder(4, STARS),
        Base64.getMimeEncoder(8, STARS),
        Base64.getMimeEncoder(13, STARS).withoutPadding(),
        Base64.getMimeEncoder(8, new byte[0]),
        Base64.getMimeEncoder(3, STARS),
    };

    static void encoderSizes() {
        for (int k = 0; k < ENCODERS.length; k++) {
            Base64.Encoder e = ENCODERS[k];
            t("bytewise " + k, () -> {
                Sink s = new Sink();
                OutputStream o = e.wrap(s);
                for (int i = 0; i < 14; i++) {
                    LOG.append(" [").append(i).append(']');
                    o.write(250 + i);
                }
                LOG.append(" [close]");
                o.close();
                LOG.append(" = ").append(s.text());
            });
            // bytes held from before, then an array that ends at every remainder
            for (int pre = 0; pre <= 2; pre++) {
                for (int n = 0; n <= 9; n++) {
                    int first = pre;
                    int then = n;
                    t("pieces " + k + " " + pre + "+" + n, () -> {
                        Sink s = new Sink();
                        OutputStream o = e.wrap(s);
                        o.write(bytes(first));
                        LOG.append(" [then]");
                        o.write(bytes(then));
                        LOG.append(" [close]");
                        o.close();
                        LOG.append(" = ").append(s.text());
                    });
                }
            }
            t("steps " + k, () -> {
                Sink s = new Sink();
                OutputStream o = e.wrap(s);
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                int[] steps = {1, -1, -1, 1, 1, 1, 2, 4, 5, 3, 7, 12, 9, 0, 6, 20, 2, 57, 58, 1, 56};
                for (int n : steps) {
                    LOG.append(" [").append(n).append(']');
                    if (n < 0) {
                        o.write('x');
                        all.write('x');
                    } else {
                        o.write(bytes(n));
                        all.write(bytes(n));
                    }
                }
                o.close();
                LOG.append(" same=").append(Arrays.equals(s.data.toByteArray(), e.encode(all.toByteArray())));
            });
            for (int n : new int[] {6093, 6094, 20_000}) {
                int size = n;
                t("large " + k + " " + n, () -> {
                    int[] calls = {0};
                    int[] longest = {0};
                    int[] arrays = {0};
                    ByteArrayOutputStream data = new ByteArrayOutputStream();
                    OutputStream o = e.wrap(new OutputStream() {
                        @Override
                        public void write(int b) {
                            calls[0]++;
                            data.write(b);
                        }

                        @Override
                        public void write(byte[] b, int off, int len) {
                            calls[0]++;
                            longest[0] = Math.max(longest[0], len);
                            arrays[0] = Math.max(arrays[0], b.length);
                            data.write(b, off, len);
                        }
                    });
                    o.write(1);
                    o.write(bytes(size), 1, size - 1);
                    LOG.append(" calls=").append(calls[0]).append(" longest=").append(longest[0])
                            .append(" array=").append(arrays[0]);
                    o.close();
                    byte[] whole = bytes(size);
                    whole[0] = 1;
                    LOG.append(" then=").append(calls[0]).append(" same=")
                            .append(Arrays.equals(data.toByteArray(), e.encode(whole)));
                });
            }
        }
    }

    static void encoderMisuse() throws IOException {
        Base64.Encoder basic = Base64.getEncoder();
        t("wrap null", () -> basic.wrap((OutputStream) null));
        t("a filter stream", () -> LOG.append(basic.wrap(new Sink()) instanceof FilterOutputStream));
        t("offset and length", () -> {
            Sink s = new Sink();
            OutputStream o = basic.wrap(s);
            o.write(bytes(10), 2, 7);
            o.close();
        });
        t("wide values", () -> {
            Sink s = new Sink();
            OutputStream o = basic.wrap(s);
            o.write(0x1FF);
            o.write(-1);
            o.write(256);
            o.close();
        });
        t("null array", () -> basic.wrap(new Sink()).write((byte[]) null));
        t("null array range", () -> basic.wrap(new Sink()).write(null, -1, 5));
        int[][] ranges = {
            {-1, 1}, {0, -1}, {0, 4}, {4, 0}, {3, 1}, {2, Integer.MAX_VALUE}, {-1, 0}, {3, 0}, {0, 0},
        };
        for (int[] r : ranges) {
            t("range " + r[0] + " " + r[1], () -> basic.wrap(new Sink()).write(bytes(3), r[0], r[1]));
        }
        t("flush", () -> {
            Sink s = new Sink();
            OutputStream o = basic.wrap(s);
            o.flush();
            for (int i = 0; i < 4; i++) {
                o.write(i);
                o.flush();
            }
            o.close();
        });
        t("close twice", () -> {
            Sink s = new Sink();
            OutputStream o = basic.wrap(s);
            o.write(1);
            o.close();
            LOG.append(" again");
            o.close();
        });
        Sink sink = new Sink();
        OutputStream closed = basic.wrap(sink);
        closed.write(1);
        closed.close();
        t("closed write int", () -> closed.write(1));
        t("closed write array", () -> closed.write(bytes(3)));
        t("closed write empty", () -> closed.write(bytes(0)));
        t("closed write nothing", () -> closed.write(bytes(3), 1, 0));
        t("closed write null", () -> closed.write((byte[]) null));
        t("closed write bad range", () -> closed.write(bytes(3), 2, 5));
        t("closed write null range", () -> closed.write(null, -1, 5));
        t("closed flush", () -> closed.flush());
        t("closed close", () -> closed.close());
    }

    static void encoderFailures() {
        for (int fail = 1; fail <= 8; fail++) {
            for (int k : new int[] {0, 6, 7}) {
                int at = fail;
                Base64.Encoder e = ENCODERS[k];
                t("arrays, write " + fail + " fails, " + k, () -> {
                    Sink s = new Sink();
                    s.failWrite = at;
                    OutputStream o = e.wrap(s);
                    // Each array ends on a whole unit, after none, one or two held bytes.
                    for (int step = 0; step < 5; step++) {
                        int from = step;
                        for (int i = 0; i < step % 3; i++) {
                            int value = i;
                            attempt(() -> o.write(value));
                        }
                        attempt(() -> o.write(bytes(30), from * 3, 12 - from % 3));
                    }
                    attempt(o::close);
                    LOG.append(" again");
                    attempt(o::close);
                    attempt(() -> o.write(5));
                    LOG.append(" = ").append(s.text());
                });
                t("bytes, write " + fail + " fails, " + k, () -> {
                    Sink s = new Sink();
                    s.failWrite = at;
                    OutputStream o = e.wrap(s);
                    for (int step = 0; step < 11; step++) {
                        int value = step;
                        attempt(() -> o.write(value));
                    }
                    attempt(o::close);
                    LOG.append(" = ").append(s.text());
                });
            }
        }
        // A write below fails during write(byte[]). The held bytes stay if the unit that completes
        // them fails, and nothing is held once it has gone out. Base64StreamAfterFailure
        // has the cases where another unit fails and the array leaves bytes over.
        for (int k : new int[] {0, 6}) {
            int writesPerUnit = k == 0 ? 1 : 2;
            for (int held = 0; held <= 2; held++) {
                for (int length = 3; length <= 12; length++) {
                    // Without lines, the held bytes' unit is one write and all later units another.
                    int afterHeld = held == 0 ? length : length - (3 - held);
                    int writes = k == 0 ? (held > 0 ? 1 : 0) + (afterHeld >= 3 ? 1 : 0) : (held + length) / 3 * 2;
                    for (int failing = 1; failing <= writes; failing++) {
                        boolean completing = held > 0 && failing <= writesPerUnit;
                        if (!completing && afterHeld % 3 != 0) continue;
                        int first = held;
                        int then = length;
                        int at = failing;
                        Base64.Encoder e = ENCODERS[k];
                        t("after a failure " + k + " " + held + " " + length + " " + failing, () -> {
                            Sink s = new Sink();
                            s.quiet = true;
                            OutputStream o = e.wrap(s);
                            o.write(new byte[] {0x21, 0x22, 0x23});
                            for (int i = 0; i < first; i++) o.write(0x11 + 0x11 * i);
                            byte[] big = new byte[then];
                            for (int i = 0; i < big.length; i++) big[i] = (byte) (0x40 + i);
                            s.failWrite = s.writes + at;
                            attempt(() -> o.write(big));
                            s.failWrite = 0;
                            s.data.reset();
                            o.write(new byte[] {(byte) 0xaa, (byte) 0xbb, (byte) 0xcc});
                            o.close();
                            LOG.append(' ').append(s.text());
                        });
                    }
                }
            }
        }
        t("flush fails", () -> {
            Sink s = new Sink();
            s.failFlush = true;
            OutputStream o = Base64.getEncoder().wrap(s);
            o.write(1);
            attempt(o::flush);
            o.write(bytes(2));
            o.close();
        });
        t("close fails", () -> {
            Sink s = new Sink();
            s.failClose = true;
            OutputStream o = Base64.getEncoder().wrap(s);
            o.write(1);
            attempt(o::close);
            LOG.append(" again");
            attempt(o::close);
            attempt(() -> o.write(1));
        });
        t("last unit fails", () -> {
            Sink s = new Sink();
            s.failClose = true;
            s.failWrite = 1;
            OutputStream o = Base64.getEncoder().wrap(s);
            o.write(1);
            attempt(o::close);
            LOG.append(" again");
            attempt(o::close);
        });
        t("try with resources", () -> {
            Sink s = new Sink();
            s.failClose = true;
            try (OutputStream o = Base64.getEncoder().wrap(s)) {
                o.write(1);
                throw new IllegalStateException("body");
            }
        });
        // A stream below that keeps the array it was handed finds it unchanged by close.
        t("array kept below", () -> {
            byte[][] kept = {null};
            OutputStream o = Base64.getEncoder().wrap(new OutputStream() {
                @Override
                public void write(int b) {
                }

                @Override
                public void write(byte[] b, int off, int len) {
                    kept[0] = b;
                }
            });
            o.write(bytes(4));
            o.close();
            LOG.append(' ').append(show(kept[0], 0, 4));
        });
        // The separator is the encoder's own array, handed to the stream below.
        t("separator changed afterwards", () -> {
            byte[] separator = {'*'};
            Base64.Encoder e = Base64.getMimeEncoder(4, separator);
            separator[0] = '#';
            Sink s = new Sink();
            OutputStream o = e.wrap(s);
            o.write(bytes(9));
            o.close();
        });
    }

    /** Answers read() from a list of ints and exceptions, and logs the calls. */
    static class Source extends InputStream {
        final Object[] steps;
        int at;

        Source(Object... steps) {
            this.steps = steps;
        }

        static Source of(String text) {
            Object[] steps = new Object[text.length()];
            for (int i = 0; i < steps.length; i++) steps[i] = (int) text.charAt(i);
            return new Source(steps);
        }

        @Override
        public int read() throws IOException {
            if (at >= steps.length) {
                LOG.append(" (end)");
                return -1;
            }
            Object step = steps[at++];
            if (step instanceof IOException e) throw e;
            if (step instanceof RuntimeException e) throw e;
            return (Integer) step;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            throw new AssertionError("only read() is used");
        }

        @Override
        public int available() {
            LOG.append(" (available)");
            return 1000 - at;
        }

        @Override
        public long skip(long n) {
            throw new AssertionError("only read() is used");
        }

        @Override
        public void close() throws IOException {
            LOG.append(" (close)");
        }
    }

    static final Base64.Decoder[] DECODERS = {Base64.getDecoder(), Base64.getUrlDecoder(), Base64.getMimeDecoder()};

    // Reads until two ends in a row or 12 calls, with read() for a length of 0.
    static void drain(InputStream in, Source source, int length) {
        byte[] b = new byte[Math.max(length, 1) + 1];
        int ends = 0;
        for (int i = 0; i < 12 && ends < 2; i++) {
            Arrays.fill(b, (byte) '.');
            try {
                int n = length == 0 ? in.read() : in.read(b, 1, length);
                ends = n < 0 ? ends + 1 : 0;
                LOG.append(' ').append(n);
                if (length > 0) LOG.append(':').append(hex(b));
            } catch (Throwable e) {
                ends = 0;
                failed(e);
                if (length > 0) LOG.append(':').append(hex(b));
            }
            LOG.append('@').append(source.at);
        }
    }

    static void decode(String label, int length, Object... steps) {
        for (int k = 0; k < DECODERS.length; k++) {
            Source source = new Source(steps);
            InputStream in = DECODERS[k].wrap(source);
            t(label + " " + k + " by " + length, () -> drain(in, source, length));
        }
    }

    static void decodeText(String text) {
        Object[] steps = Source.of(text).steps;
        String label = '"' + text.replace("\r", "\\r").replace("\n", "\\n") + '"';
        decode(label, 0, steps);
        decode(label, 8, steps);
    }

    static void decoderTexts() {
        // every text of up to four of these
        char[] letters = {'Q', '=', '!', '\n'};
        for (int length = 0, count = 1; length <= 4; length++, count *= 4) {
            for (int number = 0; number < count; number++) {
                char[] text = new char[length];
                for (int i = 0, rest = number; i < length; i++, rest /= 4) text[i] = letters[rest % 4];
                decodeText(new String(text));
            }
        }
        String[] texts = {
            "QUJD", "QUJDR", "QUJDRA", "QUJDRA=", "QUJDRA==", "QUJDRA===", "QUJDRA==X", "QUJDRA=X", "QUJDRA==QUJD",
            "QUI=", "QUI==", "QUI=\r\n", "QUI=!", "QQ==", "QQ=", "QQ=Q", "QQ=\r\n=", "QQ==\r\n", "=QUJ", "QUJD=",
            "QUJD==", "QUJD=Q", "QU!D", "QUJD!", "!QUJD", "QUJ!", "QU JD", "QUJD\r\n", "QUJD\r\nRUZH",
            "Q\r\nU", "QR==", "QUJ=", "Q\u00ffJD", "Q\u0000JD", "QUJDQU!D", "QUJD\r\nQ", "-_-_", "+/+/",
        };
        for (String text : texts) decodeText(text);
        // errors after good bytes, with every size of read
        for (String text : new String[] {"QUJDRE!GHIJK", "QUJDRA=X", "QUJDR", "QUJDRA==X", "QUJDREVGR0hJSg=="}) {
            for (int length = 1; length <= 7; length++) decode(text, length, Source.of(text).steps);
        }
    }

    static void decoderSources() {
        decode("end then more", 8, 81, 85, 74, 68, -1, 81, 85, 74, 68);
        decode("end at once then more", 8, -1, 81, 85, 74, 68);
        decode("end with bytes left", 2, 81, 85, 74, 68, -1, 81, 85, 74, 68);
        decode("dangling then more", 8, 81, -1, 81, 85, 74, 68);
        decode("end in padding then more", 8, 81, 85, 61, -1, 81, 85, 74, 68);
        decode("padding then more", 1, 81, 85, 61, 61, 81, 85, 74, 68);
        // what the stream below throws, at every place in the first three units
        for (int where = 0; where <= 8; where++) {
            for (Object boom : new Object[] {new IOException("below"), new IllegalStateException("below")}) {
                Object[] text = Source.of("QUJDREFGSElK").steps;
                Object[] steps = new Object[text.length + 1];
                System.arraycopy(text, 0, steps, 0, where);
                steps[where] = boom;
                System.arraycopy(text, where, steps, where + 1, text.length - where);
                for (int length : new int[] {0, 2, 8}) {
                    decode(boom.getClass().getSimpleName() + " at " + where, length, steps);
                }
            }
        }
        decode("throws in padding", 8, 81, 85, 61, new IOException("below"), 61, 81, 85, 74, 68);
        // answers outside read()'s contract
        for (int odd : new int[] {-2, -100, Integer.MIN_VALUE, 256, 256 + 'Q', 256 + '=', 1000}) {
            for (int where = 0; where < 5; where++) {
                Object[] steps = {81, 85, 74, 68, 82, 65};
                steps[where] = odd;
                decode("answers " + odd + " at " + where, 8, steps);
            }
            decode("answers " + odd + " in padding", 8, 81, 85, 61, odd);
        }
    }

    static void decoderMisuse() throws IOException {
        Base64.Decoder basic = Base64.getDecoder();
        t("wrap null", () -> basic.wrap((InputStream) null));
        t("marks", () -> {
            InputStream in = basic.wrap(Source.of("QUJD"));
            LOG.append(in.markSupported());
            in.mark(5);
            in.read();
            in.reset();
        });
        t("empty reads", () -> {
            InputStream in = basic.wrap(Source.of("QUJD"));
            LOG.append(in.read(new byte[3], 0, 0)).append(' ').append(in.read(new byte[0]));
            in.readAllBytes();
            LOG.append(" at the end ").append(in.read(new byte[3], 0, 0)).append(' ').append(in.read(new byte[3]))
                    .append(' ').append(in.read());
        });
        t("available", () -> {
            InputStream in = basic.wrap(Source.of("QUJDREVG"));
            LOG.append(in.available());
            for (int i = 0; i < 7; i++) {
                LOG.append(' ').append(in.read()).append(' ').append(in.available());
            }
        });
        t("skip", () -> {
            InputStream in = basic.wrap(Source.of("QUJDREVGR0hJSktM"));
            LOG.append(in.skip(-1)).append(' ').append(in.skip(0)).append(' ').append(in.skip(1)).append(' ')
                    .append(in.read()).append(' ').append(in.skip(4)).append(' ').append(in.read()).append(' ')
                    .append(in.skip(100)).append(' ').append(in.skip(1));
        });
        t("close twice", () -> {
            InputStream in = basic.wrap(Source.of("QUJD"));
            in.close();
            LOG.append(" again");
            in.close();
        });
        String[] calls = {
            "read", "array", "empty array", "nothing", "null", "bad range", "null range", "available", "skip",
            "skip 0", "skip -1", "reset", "mark", "readAllBytes", "readNBytes 0", "transferTo",
        };
        for (String call : calls) {
            InputStream in = basic.wrap(Source.of("QUJD"));
            in.read();
            in.close();
            t("closed " + call, () -> {
                switch (call) {
                    case "read" -> LOG.append(in.read());
                    case "array" -> LOG.append(in.read(new byte[3]));
                    case "empty array" -> LOG.append(in.read(new byte[0]));
                    case "nothing" -> LOG.append(in.read(new byte[3], 0, 0));
                    case "null" -> LOG.append(in.read(null));
                    case "bad range" -> LOG.append(in.read(new byte[3], 2, 5));
                    case "null range" -> LOG.append(in.read(null, -1, 5));
                    case "available" -> LOG.append(in.available());
                    case "skip" -> LOG.append(in.skip(5));
                    case "skip 0" -> LOG.append(in.skip(0));
                    case "skip -1" -> LOG.append(in.skip(-1));
                    case "reset" -> in.reset();
                    case "mark" -> in.mark(1);
                    case "readAllBytes" -> LOG.append(in.readAllBytes().length);
                    case "readNBytes 0" -> LOG.append(in.readNBytes(0).length);
                    default -> LOG.append(in.transferTo(new ByteArrayOutputStream()));
                }
            });
        }
        int[][] ranges = {{-1, 1}, {0, -1}, {0, 4}, {4, 0}, {3, 1}, {-1, 0}, {3, 0}, {0, 0}};
        for (int[] r : ranges) {
            t("read range " + r[0] + " " + r[1],
                    () -> LOG.append(basic.wrap(Source.of("QUJD")).read(new byte[3], r[0], r[1])));
        }
        t("read null", () -> basic.wrap(Source.of("QUJD")).read(null));
        t("read null range", () -> basic.wrap(Source.of("QUJD")).read(null, -1, 5));
        t("close fails", () -> {
            InputStream in = basic.wrap(new Source() {
                @Override
                public void close() throws IOException {
                    LOG.append(" (close)");
                    throw new IOException("close");
                }
            });
            attempt(in::close);
            attempt(in::close);
            attempt(in::read);
        });
    }

    // The bulk methods over text with a wrong character at several places.
    static void bulk() {
        byte[] data = bytes(40_000);
        String good = Base64.getEncoder().encodeToString(data);
        for (int cut : new int[] {good.length(), 24_000, 30_000, 2000, 100}) {
            String text = cut == good.length() ? good : good.substring(0, cut) + "!" + good.substring(cut + 1);
            String[] calls = {"transferTo", "readAllBytes", "skip", "skip 5000", "readNBytes", "skipNBytes", "fill"};
            for (String call : calls) {
                ByteArrayInputStream below = new ByteArrayInputStream(text.getBytes(StandardCharsets.ISO_8859_1));
                InputStream in = Base64.getDecoder().wrap(below);
                t(cut + " " + call, () -> {
                    attempt(() -> {
                        switch (call) {
                            case "transferTo" -> LOG.append(' ').append(in.transferTo(new OutputStream() {
                                @Override
                                public void write(int b) {
                                    LOG.append(" one");
                                }

                                @Override
                                public void write(byte[] b, int off, int len) {
                                    LOG.append(" +").append(len);
                                }
                            }));
                            case "readAllBytes" -> LOG.append(' ').append(Arrays.equals(in.readAllBytes(), data));
                            case "skip" -> LOG.append(' ').append(in.skip(100_000));
                            case "skip 5000" -> LOG.append(' ').append(in.skip(5000));
                            case "readNBytes" -> LOG.append(' ').append(in.readNBytes(20_000).length);
                            case "skipNBytes" -> in.skipNBytes(39_999);
                            default -> LOG.append(' ').append(in.readNBytes(new byte[30_000], 0, 30_000));
                        }
                    });
                    LOG.append(" left=").append(below.available());
                    attempt(() -> LOG.append(" next=").append(in.read()));
                });
            }
        }
    }

    // Every length through each encoder's stream and back through its decoder's.
    static void roundTrips() {
        for (int k = 0; k < ENCODERS.length - 1; k++) {
            Base64.Encoder e = ENCODERS[k];
            Base64.Decoder d = k < 2 ? DECODERS[0] : k < 4 ? DECODERS[1] : DECODERS[2];
            int kind = k;
            t("round trips " + k, () -> {
                long hash = 0;
                for (int n = 0; n <= 130; n++) {
                    byte[] data = bytes(n);
                    ByteArrayOutputStream text = new ByteArrayOutputStream();
                    try (OutputStream o = e.wrap(text)) {
                        int piece = 1 + n % 5;
                        for (int from = 0; from < n; from += piece) o.write(data, from, Math.min(piece, n - from));
                    }
                    if (!Arrays.equals(text.toByteArray(), e.encode(data))) LOG.append(" encoded differently ").append(n);
                    // the MIME separators of stars and of nothing are skipped like line breaks
                    InputStream in = d.wrap(new ByteArrayInputStream(text.toByteArray()));
                    ByteArrayOutputStream back = new ByteArrayOutputStream();
                    byte[] piece = new byte[1 + n % 7];
                    for (int got; (got = in.read(piece)) >= 0; ) back.write(piece, 0, got);
                    if (!Arrays.equals(back.toByteArray(), data)) LOG.append(" read back differently ").append(n);
                    for (byte b : text.toByteArray()) hash = hash * 31 + b;
                }
                LOG.append(' ').append(kind).append(' ').append(hash);
            });
        }
    }

    public static void main(String[] args) throws Exception {
        encoderSizes();
        encoderMisuse();
        encoderFailures();
        decoderTexts();
        decoderSources();
        decoderMisuse();
        bulk();
        roundTrips();
    }
}
