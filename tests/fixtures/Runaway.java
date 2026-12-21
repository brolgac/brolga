public final class Runaway {
    private static Object[] retained;

    public static void main(String[] args) {
        if (args.length == 0) {
            while (true) {
                // Spin without growing the heap.
            }
        }
        while (true) {
            var block = new byte[4 * 1024 * 1024];
            for (var offset = 0; offset < block.length; offset += 4096) {
                block[offset] = 1;
            }
            retained = new Object[] {retained, block};
        }
    }
}
