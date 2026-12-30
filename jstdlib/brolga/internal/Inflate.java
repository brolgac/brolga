/*
 * Altered: translated to Java. The fast loop reads eight bytes of input at once, and matches are
 * copied in blocks.
 *
 * inflate.c, inflate.h -- zlib decompression, version 1.3.1
 * Copyright (C) 1995-2022 Mark Adler
 *
 * inffast.c -- fast decoding
 * Copyright (C) 1995-2017 Mark Adler
 *
 * This software is provided 'as-is', without any express or implied
 * warranty.  In no event will the authors be held liable for any damages
 * arising from the use of this software.
 *
 * Permission is granted to anyone to use this software for any purpose,
 * including commercial applications, and to alter it and redistribute it
 * freely, subject to the following restrictions:
 *
 * 1. The origin of this software must not be misrepresented; you must not
 *    claim that you wrote the original software. If you use this software
 *    in a product, an acknowledgment in the product documentation would be
 *    appreciated but is not required.
 * 2. Altered source versions must be plainly marked as such, and must not be
 *    misrepresented as being the original software.
 * 3. This notice may not be removed or altered from any source distribution.
 *
 * Jean-loup Gailly        Mark Adler
 * jloup@gzip.org          madler@alumni.caltech.edu
 */

package brolga.internal;

import java.util.zip.Adler32;

/**
 * zlib's decompressor for the zlib and raw deflate formats. It decodes as zlib built without
 * INFLATE_STRICT and with NO_GZIP does, always called with Z_PARTIAL_FLUSH.
 *
 * <p>The public fields are those of zlib's z_stream. A caller sets the input and output fields,
 * calls {@link #inflate}, and reads how far they moved. Both arrays must be non-null and hold the
 * ranges the fields give. No array is kept for a later call.
 *
 * <p>The only memory that depends on the data is the 32 KiB window, which is made once.
 */
public final class Inflate {
    public static final int Z_OK = 0;
    public static final int Z_STREAM_END = 1;
    public static final int Z_NEED_DICT = 2;
    public static final int Z_STREAM_ERROR = -2;
    public static final int Z_DATA_ERROR = -3;
    public static final int Z_BUF_ERROR = -5;

    private static final int WINDOW_SIZE = 1 << 15;

    // The modes of inflate.h in its order, which the comparisons below rely on. The gzip modes,
    // and those for memory errors and resynchronizing, are not translated.
    private static final int HEAD = 0;      // waiting for the zlib header
    private static final int DICTID = 1;    // waiting for the dictionary check value
    private static final int DICT = 2;      // waiting for setDictionary
    private static final int TYPE = 3;      // waiting for the block type bits
    private static final int TYPEDO = 4;    // the same, without the check to stop at a block
    private static final int STORED = 5;    // waiting for a stored block's length
    private static final int COPY_ = 6;     // the same as COPY, the first time in
    private static final int COPY = 7;      // copying a stored block
    private static final int TABLE = 8;     // waiting for the dynamic block's table sizes
    private static final int LENLENS = 9;   // waiting for the code length code lengths
    private static final int CODELENS = 10; // waiting for length, literal and distance lengths
    private static final int LEN_ = 11;     // the same as LEN, the first time in
    private static final int LEN = 12;      // waiting for a length, literal or end of block code
    private static final int LENEXT = 13;   // waiting for length extra bits
    private static final int DIST = 14;     // waiting for a distance code
    private static final int DISTEXT = 15;  // waiting for distance extra bits
    private static final int MATCH = 16;    // waiting for output space to copy a string
    private static final int LIT = 17;      // waiting for output space to write a literal
    private static final int CHECK = 18;    // waiting for the check value
    private static final int DONE = 19;     // finished, until reset
    private static final int BAD = 20;      // a data error, until reset

    // z_stream

    public byte[] input;
    public int nextIn;
    public int availIn;
    public byte[] output;
    public int nextOut;
    public int availOut;
    public String msg;
    public int adler;

    // inflate_state

    private int mode;
    private boolean last;               // processing the last block
    private final boolean wrap;         // a zlib header and check value surround the data
    private boolean havedict;
    private int check;                  // protected copy of the check value
    private final Adler32 sum = new Adler32();
    private int wsize;                  // window size, or zero while it is not in use
    private int whave;                  // valid bytes in the window
    private int wnext;                  // window write index
    private byte[] window;
    private long hold;                  // input bit accumulator
    private int bits;                   // number of bits in hold
    private int length;                 // literal, or length of data to copy
    private int offset;                 // distance back to copy a string from
    private int extra;                  // extra bits needed
    private int[] lentable;             // lentable[lencode] starts the length and literal table
    private int lencode;
    private int[] disttable;
    private int distcode;
    private int lenbits;                // index bits for lencode
    private int distbits;
    private int ncode;                  // number of code length code lengths
    private int nlen;                   // number of length code lengths
    private int ndist;                  // number of distance code lengths
    private int have;                   // number of code lengths in lens
    private int next;                   // next free entry in codes
    private final char[] lens = new char[320];
    private final char[] work = new char[288];
    private final int[] codes = new int[InflateTables.ENOUGH];

    /** With {@code nowrap} the data is raw deflate, and otherwise it is in the zlib format. */
    public Inflate(boolean nowrap) {
        wrap = !nowrap;
        reset();
    }

    /** inflateReset. The window's array is kept for the next stream. */
    public void reset() {
        wsize = 0;
        whave = 0;
        wnext = 0;
        msg = null;
        if (wrap) {
            adler = 1;
        }
        mode = HEAD;
        last = false;
        havedict = false;
        hold = 0;
        bits = 0;
        lentable = codes;
        lencode = 0;
        disttable = codes;
        distcode = 0;
        next = 0;
    }

    /** inflateSetDictionary. */
    public int setDictionary(byte[] dictionary, int start, int dictLength) {
        if (wrap && mode != DICT) {
            return Z_STREAM_ERROR;
        }

        // check for the correct dictionary identifier
        if (mode == DICT) {
            Adler32 id = new Adler32();
            id.update(dictionary, start, dictLength);
            if ((int) id.getValue() != check) {
                return Z_DATA_ERROR;
            }
        }

        // copy the dictionary to the window, which appends to an existing one
        updateWindow(dictionary, start + dictLength, dictLength);
        havedict = true;
        return Z_OK;
    }

    /** Puts the last {@code copy} bytes before {@code from[end]} into the circular window. */
    private void updateWindow(byte[] from, int end, int copy) {
        if (window == null) {
            window = new byte[WINDOW_SIZE];
        }

        // if the window is not in use yet, initialize it
        if (wsize == 0) {
            wsize = WINDOW_SIZE;
            wnext = 0;
            whave = 0;
        }

        // copy wsize or fewer bytes
        if (copy >= wsize) {
            System.arraycopy(from, end - wsize, window, 0, wsize);
            wnext = 0;
            whave = wsize;
        } else {
            int dist = wsize - wnext;
            if (dist > copy) {
                dist = copy;
            }
            System.arraycopy(from, end - copy, window, wnext, dist);
            copy -= dist;
            if (copy != 0) {
                System.arraycopy(from, end - copy, window, 0, copy);
                wnext = copy;
                whave = wsize;
            } else {
                wnext += dist;
                if (wnext == wsize) {
                    wnext = 0;
                }
                if (whave < wsize) {
                    whave += dist;
                }
            }
        }
    }

    /** Adds output to the check value. */
    private void updateCheck(byte[] bytes, int start, int count) {
        sum.update(bytes, start, count);
        check = (int) sum.getValue();
        adler = check;
    }

    /** Starts the check value of the data. */
    private void startCheck() {
        sum.reset();
        check = 1;
        adler = 1;
    }

    /**
     * inflate. Decodes until the input or the output space runs out, or the stream ends, needs a
     * dictionary or turns out to be damaged.
     *
     * <p>Each turn of the loop runs the current mode. A mode that needs more input or output
     * space than there is leaves through {@code leave}, and runs again on the next call.
     */
    @SuppressWarnings("fallthrough")
    public int inflate() {
        byte[] input = this.input;
        byte[] output = this.output;
        if (mode == TYPE) {
            mode = TYPEDO; // skip check
        }

        // LOAD
        int put = nextOut;
        int left = availOut;
        int inPos = nextIn; // zlib's next
        int avail = availIn; // zlib's have
        long hold = this.hold;
        int bits = this.bits;

        int in = avail;
        int out = left;
        int ret = Z_OK;
        int copy;
        int here;

        leave:
        for (;;) {
            switch (mode) {
                case HEAD:
                    if (!wrap) {
                        mode = TYPEDO;
                        break;
                    }
                    while (bits < 16) {
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    if (((((int) hold & 0xff) << 8) + (int) (hold >>> 8)) % 31 != 0) {
                        msg = "incorrect header check";
                        mode = BAD;
                        break;
                    }
                    if (((int) hold & 0xf) != 8) { // Z_DEFLATED
                        msg = "unknown compression method";
                        mode = BAD;
                        break;
                    }
                    hold >>>= 4;
                    bits -= 4;
                    if (((int) hold & 0xf) + 8 > 15) {
                        msg = "invalid window size";
                        mode = BAD;
                        break;
                    }
                    startCheck();
                    mode = (hold & 0x200) != 0 ? DICTID : TYPE;
                    hold = 0;
                    bits = 0;
                    break;
                case DICTID:
                    while (bits < 32) {
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    check = Integer.reverseBytes((int) hold);
                    adler = check;
                    hold = 0;
                    bits = 0;
                    mode = DICT;
                    // fall through
                case DICT:
                    if (!havedict) {
                        // RESTORE
                        nextOut = put;
                        availOut = left;
                        nextIn = inPos;
                        availIn = avail;
                        this.hold = hold;
                        this.bits = bits;
                        return Z_NEED_DICT;
                    }
                    startCheck();
                    mode = TYPE;
                    // fall through
                case TYPE:
                    // fall through
                case TYPEDO:
                    if (last) {
                        hold >>>= bits & 7;
                        bits -= bits & 7;
                        mode = CHECK;
                        break;
                    }
                    while (bits < 3) {
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    last = (hold & 1) != 0;
                    hold >>>= 1;
                    bits -= 1;
                    switch ((int) hold & 3) {
                        case 0: // stored block
                            mode = STORED;
                            break;
                        case 1: // fixed block
                            lentable = InflateTables.FIXED;
                            lencode = InflateTables.LENFIX;
                            lenbits = 9;
                            disttable = InflateTables.FIXED;
                            distcode = InflateTables.DISTFIX;
                            distbits = 5;
                            mode = LEN_;
                            break;
                        case 2: // dynamic block
                            mode = TABLE;
                            break;
                        default:
                            msg = "invalid block type";
                            mode = BAD;
                            break;
                    }
                    hold >>>= 2;
                    bits -= 2;
                    break;
                case STORED:
                    hold >>>= bits & 7; // go to a byte boundary
                    bits -= bits & 7;
                    while (bits < 32) {
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    if ((hold & 0xffff) != ((hold >>> 16) ^ 0xffff)) {
                        msg = "invalid stored block lengths";
                        mode = BAD;
                        break;
                    }
                    length = (int) hold & 0xffff;
                    hold = 0;
                    bits = 0;
                    mode = COPY_;
                    // fall through
                case COPY_:
                    mode = COPY;
                    // fall through
                case COPY:
                    copy = length;
                    if (copy != 0) {
                        if (copy > avail) {
                            copy = avail;
                        }
                        if (copy > left) {
                            copy = left;
                        }
                        if (copy == 0) {
                            break leave;
                        }
                        System.arraycopy(input, inPos, output, put, copy);
                        avail -= copy;
                        inPos += copy;
                        left -= copy;
                        put += copy;
                        length -= copy;
                        break;
                    }
                    mode = TYPE;
                    break;
                case TABLE:
                    while (bits < 14) {
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    nlen = ((int) hold & 0x1f) + 257;
                    hold >>>= 5;
                    bits -= 5;
                    ndist = ((int) hold & 0x1f) + 1;
                    hold >>>= 5;
                    bits -= 5;
                    ncode = ((int) hold & 0xf) + 4;
                    hold >>>= 4;
                    bits -= 4;
                    if (nlen > 286 || ndist > 30) {
                        msg = "too many length or distance symbols";
                        mode = BAD;
                        break;
                    }
                    have = 0;
                    mode = LENLENS;
                    // fall through
                case LENLENS:
                    while (have < ncode) {
                        while (bits < 3) {
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        lens[InflateTables.ORDER[have++]] = (char) ((int) hold & 7);
                        hold >>>= 3;
                        bits -= 3;
                    }
                    while (have < 19) {
                        lens[InflateTables.ORDER[have++]] = 0;
                    }
                    next = 0;
                    lentable = codes;
                    lencode = next;
                    int built = InflateTables.build(InflateTables.CODES, lens, 0, 19, codes, next, 7, work);
                    if (built < 0) {
                        msg = "invalid code lengths set";
                        mode = BAD;
                        break;
                    }
                    next += built >>> 8;
                    lenbits = built & 0xff;
                    have = 0;
                    mode = CODELENS;
                    // fall through
                case CODELENS:
                    while (have < nlen + ndist) {
                        for (;;) {
                            here = lentable[lencode + ((int) hold & ((1 << lenbits) - 1))];
                            if ((here >>> 8 & 0xff) <= bits) {
                                break;
                            }
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        int hereBits = here >>> 8 & 0xff;
                        int val = here >>> 16;
                        if (val < 16) {
                            hold >>>= hereBits;
                            bits -= hereBits;
                            lens[have++] = (char) val;
                        } else {
                            // 16 repeats the last length, and 17 and 18 repeat zero.
                            int repeatBits = val == 16 ? 2 : val == 17 ? 3 : 7;
                            while (bits < hereBits + repeatBits) {
                                if (avail == 0) {
                                    break leave;
                                }
                                avail--;
                                hold += (input[inPos++] & 0xffL) << bits;
                                bits += 8;
                            }
                            hold >>>= hereBits;
                            bits -= hereBits;
                            int repeated = 0;
                            if (val == 16) {
                                if (have == 0) {
                                    msg = "invalid bit length repeat";
                                    mode = BAD;
                                    break;
                                }
                                repeated = lens[have - 1];
                            }
                            copy = (val == 18 ? 11 : 3) + ((int) hold & ((1 << repeatBits) - 1));
                            hold >>>= repeatBits;
                            bits -= repeatBits;
                            if (have + copy > nlen + ndist) {
                                msg = "invalid bit length repeat";
                                mode = BAD;
                                break;
                            }
                            while (copy-- != 0) {
                                lens[have++] = (char) repeated;
                            }
                        }
                    }

                    // handle error breaks in the loop
                    if (mode == BAD) {
                        break;
                    }

                    // check for an end-of-block code (better have one)
                    if (lens[256] == 0) {
                        msg = "invalid code -- missing end-of-block";
                        mode = BAD;
                        break;
                    }

                    // Build the code tables. The root sizes 9 and 6 fix ENOUGH.
                    next = 0;
                    lentable = codes;
                    lencode = next;
                    built = InflateTables.build(InflateTables.LENS, lens, 0, nlen, codes, next, 9, work);
                    if (built < 0) {
                        msg = "invalid literal/lengths set";
                        mode = BAD;
                        break;
                    }
                    next += built >>> 8;
                    lenbits = built & 0xff;
                    disttable = codes;
                    distcode = next;
                    built = InflateTables.build(InflateTables.DISTS, lens, nlen, ndist, codes, next, 6, work);
                    if (built < 0) {
                        msg = "invalid distances set";
                        mode = BAD;
                        break;
                    }
                    next += built >>> 8;
                    distbits = built & 0xff;
                    mode = LEN_;
                    // fall through
                case LEN_:
                    mode = LEN;
                    // fall through
                case LEN:
                    if (avail >= 8 && left >= 258) {
                        nextOut = put;
                        availOut = left;
                        nextIn = inPos;
                        availIn = avail;
                        this.hold = hold;
                        this.bits = bits;
                        inflateFast(out);
                        put = nextOut;
                        left = availOut;
                        inPos = nextIn;
                        avail = availIn;
                        hold = this.hold;
                        bits = this.bits;
                        break;
                    }
                    for (;;) {
                        here = lentable[lencode + ((int) hold & ((1 << lenbits) - 1))];
                        if ((here >>> 8 & 0xff) <= bits) {
                            break;
                        }
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    if ((here & 0xff) != 0 && (here & 0xf0) == 0) {
                        int parent = here;
                        int parentBits = parent >>> 8 & 0xff;
                        int mask = (1 << parentBits + (parent & 0xff)) - 1;
                        for (;;) {
                            here = lentable[lencode + (parent >>> 16) + (((int) hold & mask) >>> parentBits)];
                            if (parentBits + (here >>> 8 & 0xff) <= bits) {
                                break;
                            }
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        hold >>>= parentBits;
                        bits -= parentBits;
                    }
                    hold >>>= here >>> 8 & 0xff;
                    bits -= here >>> 8 & 0xff;
                    length = here >>> 16;
                    if ((here & 0xff) == 0) { // literal
                        mode = LIT;
                        break;
                    }
                    if ((here & 32) != 0) { // end of block
                        mode = TYPE;
                        break;
                    }
                    if ((here & 64) != 0) {
                        msg = "invalid literal/length code";
                        mode = BAD;
                        break;
                    }
                    extra = here & 15;
                    mode = LENEXT;
                    // fall through
                case LENEXT:
                    if (extra != 0) {
                        while (bits < extra) {
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        length += (int) hold & ((1 << extra) - 1);
                        hold >>>= extra;
                        bits -= extra;
                    }
                    mode = DIST;
                    // fall through
                case DIST:
                    for (;;) {
                        here = disttable[distcode + ((int) hold & ((1 << distbits) - 1))];
                        if ((here >>> 8 & 0xff) <= bits) {
                            break;
                        }
                        if (avail == 0) {
                            break leave;
                        }
                        avail--;
                        hold += (input[inPos++] & 0xffL) << bits;
                        bits += 8;
                    }
                    if ((here & 0xf0) == 0) {
                        int parent = here;
                        int parentBits = parent >>> 8 & 0xff;
                        int mask = (1 << parentBits + (parent & 0xff)) - 1;
                        for (;;) {
                            here = disttable[distcode + (parent >>> 16) + (((int) hold & mask) >>> parentBits)];
                            if (parentBits + (here >>> 8 & 0xff) <= bits) {
                                break;
                            }
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        hold >>>= parentBits;
                        bits -= parentBits;
                    }
                    hold >>>= here >>> 8 & 0xff;
                    bits -= here >>> 8 & 0xff;
                    if ((here & 64) != 0) {
                        msg = "invalid distance code";
                        mode = BAD;
                        break;
                    }
                    offset = here >>> 16;
                    extra = here & 15;
                    mode = DISTEXT;
                    // fall through
                case DISTEXT:
                    if (extra != 0) {
                        while (bits < extra) {
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        offset += (int) hold & ((1 << extra) - 1);
                        hold >>>= extra;
                        bits -= extra;
                    }
                    mode = MATCH;
                    // fall through
                case MATCH:
                    if (left == 0) {
                        break leave;
                    }
                    byte[] source;
                    int at;
                    copy = out - left;
                    if (offset > copy) { // copy from the window
                        copy = offset - copy;
                        if (copy > whave) {
                            msg = "invalid distance too far back";
                            mode = BAD;
                            break;
                        }
                        if (copy > wnext) {
                            copy -= wnext;
                            at = wsize - copy;
                        } else {
                            at = wnext - copy;
                        }
                        source = window;
                        if (copy > length) {
                            copy = length;
                        }
                    } else { // copy from the output
                        source = output;
                        at = put - offset;
                        copy = length;
                    }
                    if (copy > left) {
                        copy = left;
                    }
                    left -= copy;
                    length -= copy;
                    if (source == output) {
                        copyMatch(output, put, offset, copy);
                    } else {
                        System.arraycopy(source, at, output, put, copy);
                    }
                    put += copy;
                    if (length == 0) {
                        mode = LEN;
                    }
                    break;
                case LIT:
                    if (left == 0) {
                        break leave;
                    }
                    output[put++] = (byte) length;
                    left--;
                    mode = LEN;
                    break;
                case CHECK:
                    if (wrap) {
                        while (bits < 32) {
                            if (avail == 0) {
                                break leave;
                            }
                            avail--;
                            hold += (input[inPos++] & 0xffL) << bits;
                            bits += 8;
                        }
                        out -= left;
                        if (out != 0) {
                            updateCheck(output, put - out, out);
                        }
                        out = left;
                        if (Integer.reverseBytes((int) hold) != check) {
                            msg = "incorrect data check";
                            mode = BAD;
                            break;
                        }
                        hold = 0;
                        bits = 0;
                    }
                    mode = DONE;
                    // fall through
                case DONE:
                    ret = Z_STREAM_END;
                    break leave;
                case BAD:
                    ret = Z_DATA_ERROR;
                    break leave;
                default:
                    throw new IllegalStateException("inflate mode " + mode);
            }
        }

        // Return, updating the check value and the window. RESTORE comes first.
        nextOut = put;
        availOut = left;
        nextIn = inPos;
        availIn = avail;
        this.hold = hold;
        this.bits = bits;
        if (wsize != 0 || (out != left && mode < BAD)) {
            updateWindow(output, put, out - left);
        }
        in -= avail;
        out -= left;
        if (wrap && out != 0) {
            updateCheck(output, put - out, out);
        }

        // no progress is a buffer error
        if (in == 0 && out == 0 && ret == Z_OK) {
            ret = Z_BUF_ERROR;
        }
        return ret;
    }

    /**
     * inflate_fast (inffast.c). Decodes until less than 8 bytes of input or 258 of output space are
     * left, a block ends or the data is wrong. {@code start} is the output space that
     * {@link #inflate} began with, and the mode is LEN. On return it is LEN, TYPE or BAD.
     *
     * <p>A length and its distance take at most 48 bits of input and give at most 258 bytes, so
     * nothing in the loop asks whether there is enough of either. Unlike zlib, which adds two bytes
     * of input at a time and needs 6, this reads 8 at once.
     */
    private void inflateFast(int start) {
        byte[] input = this.input;
        byte[] output = this.output;
        int in = nextIn;
        int out = nextOut;
        int last = in + (availIn - 7);              // have enough input while in < last
        int end = out + (availOut - 257);           // enough space available while out < end
        int beg = out - (start - availOut);         // inflate's first nextOut
        long hold = this.hold;
        int bits = this.bits;
        int[] lentable = this.lentable;
        int lencode = this.lencode;
        int[] disttable = this.disttable;
        int distcode = this.distcode;
        int lmask = (1 << lenbits) - 1;
        int dmask = (1 << distbits) - 1;

        do {
            if (bits < 48) {
                // The bits of hold above the count are the input's too, so reading them again
                // changes nothing. in moves by the whole bytes that fit, and 56 to 63 bits are held.
                hold |= ByteViews.getLongLittle(input, in) << bits;
                in += 63 - bits >> 3;
                bits |= 56;
            }
            int here = lentable[lencode + ((int) hold & lmask)];
            if ((here & 0xf0) == 0 && (here & 0xff) != 0) { // 2nd level length code
                hold >>>= here >>> 8 & 0xff;
                bits -= here >>> 8 & 0xff;
                here = lentable[lencode + (here >>> 16) + ((int) hold & ((1 << (here & 0xff)) - 1))];
            }
            hold >>>= here >>> 8 & 0xff;
            bits -= here >>> 8 & 0xff;
            if ((here & 0xff) == 0) { // literal
                output[out++] = (byte) (here >>> 16);
                continue;
            }
            if ((here & 16) == 0) {
                if ((here & 32) != 0) { // end of block
                    mode = TYPE;
                } else {
                    msg = "invalid literal/length code";
                    mode = BAD;
                }
                break;
            }
            int len = here >>> 16;
            int op = here & 15; // number of extra bits
            if (op != 0) {
                len += (int) hold & ((1 << op) - 1);
                hold >>>= op;
                bits -= op;
            }
            here = disttable[distcode + ((int) hold & dmask)];
            if ((here & 0xf0) == 0) { // 2nd level distance code
                hold >>>= here >>> 8 & 0xff;
                bits -= here >>> 8 & 0xff;
                here = disttable[distcode + (here >>> 16) + ((int) hold & ((1 << (here & 0xff)) - 1))];
            }
            hold >>>= here >>> 8 & 0xff;
            bits -= here >>> 8 & 0xff;
            if ((here & 16) == 0) {
                msg = "invalid distance code";
                mode = BAD;
                break;
            }
            int dist = here >>> 16;
            op = here & 15; // number of extra bits
            dist += (int) hold & ((1 << op) - 1);
            hold >>>= op;
            bits -= op;
            op = dist - (out - beg); // distance back in the window
            if (op > 0) {
                if (op > whave) {
                    msg = "invalid distance too far back";
                    mode = BAD;
                    break;
                }
                int copied = copyWindow(output, out, op, len);
                out += copied;
                len -= copied;
            }
            copyMatch(output, out, dist, len);
            out += len;
        } while (in < last && out < end);

        // Return unused bytes. The bits held on entry were too few for a code, so the first code used
        // them all, and what is returned was read here.
        int unused = bits >> 3;
        in -= unused;
        bits -= unused << 3;
        hold &= (1L << bits) - 1;

        nextIn = in;
        nextOut = out;
        availIn = last - in + 7;
        availOut = end - out + 257;
        this.hold = hold;
        this.bits = bits;
    }

    /**
     * Copies up to {@code len} of the bytes that begin {@code back} before the end of the window, and
     * returns how many the window had.
     */
    private int copyWindow(byte[] output, int out, int back, int len) {
        int copied = 0;
        int at = wnext - back;
        if (at < 0) { // wraps around the window
            copied = Math.min(-at, len);
            System.arraycopy(window, at + wsize, output, out, copied);
            at = 0;
        }
        int rest = Math.min(wnext - at, len - copied);
        System.arraycopy(window, at, output, out + copied, rest);
        return copied + rest;
    }

    /** Writes {@code len} bytes at {@code out}, each the one {@code dist} before it. */
    private static void copyMatch(byte[] output, int out, int dist, int len) {
        int from = out - dist;
        if (len <= 16) {
            if (dist < len || len < 4) {
                for (int stop = out + len; out < stop;) {
                    output[out++] = output[from++];
                }
            } else if (len >= 8) {
                // Two reads and writes that may overlap cover it, both read before either writes.
                long first = ByteViews.getLongLittle(output, from);
                long second = ByteViews.getLongLittle(output, from + len - 8);
                ByteViews.setLongLittle(output, out, first);
                ByteViews.setLongLittle(output, out + len - 8, second);
            } else {
                int first = ByteViews.getIntLittle(output, from);
                int second = ByteViews.getIntLittle(output, from + len - 4);
                ByteViews.setIntLittle(output, out, first);
                ByteViews.setIntLittle(output, out + len - 4, second);
            }
            return;
        }
        // What has been written repeats every dist bytes, so each round can copy twice as many.
        while (len > 0) {
            int copied = Math.min(out - from, len);
            System.arraycopy(output, from, output, out, copied);
            out += copied;
            len -= copied;
        }
    }
}
