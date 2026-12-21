package java.util.random;

/**
 * Normal and exponential samples by McFarland's modified ziggurat, the method the documentation
 * of {@link RandomGenerator#nextGaussian()} and {@link RandomGenerator#nextExponential()} names.
 * The samples have the distributions the documentation gives; they are not the values the JVM
 * returns for the same generator.
 *
 * <p>256 layers each hold 1/256 of the density and lie under it, so a draw whose low byte names
 * a layer is a sample without any test: a uniform point of the layer's rectangle has a length
 * under the density. The other low bytes lead to an overhang, the part of the density the
 * rectangles leave out. An alias table picks a piece of it, with probability proportional to its
 * area, and a point of the piece's box is kept when it lies under the density. The tables are in
 * {@link ZigguratTables}.
 */
final class Ziggurat {
    private static final int NORMAL_LAYERS = ZigguratTables.NORMAL_LENGTH.length;
    private static final int EXPONENTIAL_LAYERS = ZigguratTables.EXPONENTIAL_LENGTH.length;

    private Ziggurat() {
    }

    /** A uniform value in [0, 1) from the top 53 bits of {@code draw}. */
    private static double unit(long draw) {
        return (draw >>> 11) * 0x1p-53;
    }

    /** The overhang piece for a draw: the slot named by its low byte, or the slot's alias. */
    private static int piece(long draw, int[] alias, long[] threshold) {
        int slot = (int) draw & 0xff;
        return (draw >>> 8) < threshold[slot] ? slot : alias[slot];
    }

    static double gaussian(RandomGenerator generator) {
        long u = generator.nextLong();
        int slot = (int) u & 0xff;
        double x = slot < NORMAL_LAYERS ? unit(u) * ZigguratTables.NORMAL_LENGTH[slot]
                : gaussianOverhang(generator);
        return (u & 0x100) != 0 ? -x : x;
    }

    /**
     * Piece 0 is the tail, the last piece is the cap above the top layer, and piece i between them
     * is the wedge right of layer i. The box of a piece spans the lengths from {@code left} to the
     * length of the layer before it, and the heights from that layer's top to its own.
     */
    private static double gaussianOverhang(RandomGenerator generator) {
        int piece = piece(generator.nextLong(), ZigguratTables.NORMAL_ALIAS,
                ZigguratTables.NORMAL_THRESHOLD);
        if (piece == 0) {
            return gaussianTail(generator);
        }
        double left = piece < NORMAL_LAYERS ? ZigguratTables.NORMAL_LENGTH[piece] : 0.0;
        double width = ZigguratTables.NORMAL_LENGTH[piece - 1] - left;
        double bottom = ZigguratTables.NORMAL_HEIGHT[piece - 1];
        double height = ZigguratTables.NORMAL_HEIGHT[piece] - bottom;
        while (true) {
            double x = left + unit(generator.nextLong()) * width;
            double y = bottom + unit(generator.nextLong()) * height;
            if (y <= Math.exp(-x * x / 2)) {
                return x;
            }
        }
    }

    /** Marsaglia's tail method past the widest layer, with ziggurat exponentials. */
    private static double gaussianTail(RandomGenerator generator) {
        double edge = ZigguratTables.NORMAL_LENGTH[0];
        while (true) {
            double x = exponential(generator) / edge;
            double y = exponential(generator);
            if (y + y >= x * x) {
                return edge + x;
            }
        }
    }

    static double exponential(RandomGenerator generator) {
        // A draw that lands in the tail adds the widest layer's length and starts over, because
        // the exponential density past any point is the same density shifted.
        double shift = 0.0;
        while (true) {
            long u = generator.nextLong();
            int slot = (int) u & 0xff;
            if (slot < EXPONENTIAL_LAYERS) {
                return shift + unit(u) * ZigguratTables.EXPONENTIAL_LENGTH[slot];
            }
            int piece = piece(generator.nextLong(), ZigguratTables.EXPONENTIAL_ALIAS,
                    ZigguratTables.EXPONENTIAL_THRESHOLD);
            if (piece == 0) {
                shift += ZigguratTables.EXPONENTIAL_LENGTH[0];
                continue;
            }
            double left = piece < EXPONENTIAL_LAYERS ? ZigguratTables.EXPONENTIAL_LENGTH[piece] : 0.0;
            double width = ZigguratTables.EXPONENTIAL_LENGTH[piece - 1] - left;
            double bottom = ZigguratTables.EXPONENTIAL_HEIGHT[piece - 1];
            double height = ZigguratTables.EXPONENTIAL_HEIGHT[piece] - bottom;
            while (true) {
                double x = left + unit(generator.nextLong()) * width;
                double y = bottom + unit(generator.nextLong()) * height;
                if (y <= Math.exp(-x)) {
                    return shift + x;
                }
            }
        }
    }
}
