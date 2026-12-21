// `multianewarray`: every dimension count, partial dimensions, zero and negative lengths.

public class MultiArrays {
    static int evaluated;

    static int next(int value) {
        evaluated++;
        System.out.println("dim " + evaluated + " = " + value);
        return value;
    }

    static void tryShape(int a, int b) {
        try {
            int[][] grid = new int[a][b];
            System.out.println("ok " + grid.length);
        } catch (NegativeArraySizeException e) {
            System.out.println("NegativeArraySizeException " + e.getMessage());
        }
    }

    static void tryCube(int a, int b, int c) {
        try {
            long[][][] cube = new long[a][b][c];
            System.out.println("ok " + cube.length);
        } catch (NegativeArraySizeException e) {
            System.out.println("NegativeArraySizeException " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        int[][] grid = new int[3][4];
        int total = 0;
        for (int i = 0; i < grid.length; i++) {
            for (int j = 0; j < grid[i].length; j++) {
                grid[i][j] = i * 10 + j;
                total += grid[i][j];
            }
        }
        System.out.println(grid.length + "x" + grid[0].length + " sum " + total);
        System.out.println(grid[0] != grid[1]);

        double[][][] cube = new double[2][3][4];
        cube[1][2][3] = 2.5;
        System.out.println(cube[1][2][3] + cube[0][0][0]);
        System.out.println(cube[1].length + " " + cube[1][2].length);

        // Fewer counts than the type has dimensions: the last allocated level holds nulls.
        int[][][] partial = new int[2][3][];
        System.out.println(partial[1].length + " " + (partial[1][2] == null));
        partial[1][2] = new int[5];
        System.out.println(partial[1][2].length);
        int[][] rows = new int[4][];
        System.out.println(rows.length + " " + (rows[3] == null));

        // Default values of every element kind.
        boolean[][] flags = new boolean[2][2];
        char[][] chars = new char[2][2];
        byte[][] bytes = new byte[1][3];
        short[][] shorts = new short[1][3];
        float[][] floats = new float[1][1];
        long[][] longs = new long[2][2];
        String[][] names = new String[2][2];
        Object[][] objects = new Object[1][2];
        System.out.println(flags[1][1] + " " + (int) chars[1][1] + " " + bytes[0][2] + " "
                + shorts[0][2] + " " + floats[0][0] + " " + longs[1][1] + " " + names[1][1]
                + " " + objects[0][1]);
        names[0][1] = "x";
        System.out.println(names[0][1] + names[1][0]);

        // A zero count allocates nothing below it.
        int[][] noRows = new int[0][5];
        System.out.println(noRows.length);
        int[][] emptyRows = new int[3][0];
        System.out.println(emptyRows.length + " " + emptyRows[2].length);
        int[][][] emptyMiddle = new int[2][0][7];
        System.out.println(emptyMiddle[1].length);

        // Every count is evaluated, left to right, before anything is allocated.
        int[][][] ordered = new int[next(1)][next(2)][next(3)];
        System.out.println(ordered[0][1].length);

        tryShape(2, -1);
        tryShape(-2, -3);
        tryShape(0, -3);
        tryShape(-1, 0);
        tryCube(1, 2, -5);
        tryCube(0, 0, -6);
        tryCube(3, 0, 0);

        Object asObject = new int[2][2];
        System.out.println(asObject instanceof int[][]);
        System.out.println(asObject instanceof Object[]);
        System.out.println(((Object[]) asObject).length);
    }
}
