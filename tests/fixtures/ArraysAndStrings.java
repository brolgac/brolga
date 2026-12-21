public class ArraysAndStrings {
    static int sumInts(int[] xs) {
        int total = 0;
        for (int i = 0; i < xs.length; i++) {
            total += xs[i];
        }
        return total;
    }

    public static void main(String[] args) {
        int[] ints = new int[5];
        for (int i = 0; i < ints.length; i++) {
            ints[i] = (i + 1) * 10;
        }
        System.out.println(ints.length);
        System.out.println(sumInts(ints));

        byte[] bytes = new byte[3];
        bytes[0] = -128;
        bytes[1] = 0;
        bytes[2] = 127;
        System.out.println((int) bytes[0]);
        System.out.println((int) bytes[2]);

        boolean[] bools = new boolean[2];
        bools[0] = true;
        bools[1] = false;
        System.out.println(bools[0]);
        System.out.println(bools[1]);

        char[] chars = new char[3];
        chars[0] = 'J';
        chars[1] = 'V';
        chars[2] = 'M';
        System.out.println(chars[0]);
        System.out.println(chars[2]);

        double[] doubles = new double[2];
        doubles[0] = 1.5;
        doubles[1] = 2.25;
        System.out.println(doubles[0] + doubles[1]);

        // 2D jagged array
        int[][] grid = new int[3][];
        for (int r = 0; r < grid.length; r++) {
            grid[r] = new int[r + 1];
            for (int c = 0; c < grid[r].length; c++) {
                grid[r][c] = (r + 1) * 10 + c;
            }
        }
        System.out.println(grid[2][2]);

        // Strings, interning, virtual methods on Object/String
        String a = "hello";
        String b = "hello";
        String c = " world";
        String joined = a.concat(c);
        System.out.println(a == b);
        System.out.println(joined);
        System.out.println(joined.length());
        System.out.println(joined.charAt(0));
        System.out.println(joined.charAt(6));
        System.out.println(joined.equals("hello world"));
        System.out.println(joined.equals("other"));
        System.out.println(joined.hashCode());

        // Polymorphic dispatch through Object reference into String.equals
        Object asObj = joined;
        System.out.println(asObj.equals("hello world"));
        System.out.println(asObj.hashCode());

        String[] words = new String[2];
        words[0] = a;
        words[1] = joined;
        System.out.println(words[1]);
    }
}
