// Multidimensional arrays allocated while collections run. Under `JRT_GC_STRESS=1` every
// allocation collects, so each partly built array must stay reachable while its inner arrays
// are allocated; an unrooted outer array is swept and its contents read back wrong.

public class MultiArrayGcStress {
    static long fillAndSum(long[][] grid) {
        long sum = 0;
        for (int i = 0; i < grid.length; i++) {
            for (int j = 0; j < grid[i].length; j++) {
                grid[i][j] = (long) i * 1000 + j;
            }
        }
        for (long[] row : grid) {
            for (long v : row) {
                sum += v;
            }
        }
        return sum;
    }

    public static void main(String[] args) {
        long checksum = 0;
        Object[] keep = new Object[8];
        for (int round = 0; round < 40; round++) {
            long[][] grid = new long[16 + round % 5][9];
            checksum += fillAndSum(grid);

            String[][][] labels = new String[3][4][2];
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 4; j++) {
                    labels[i][j][1] = "r" + round + "i" + i + "j" + j;
                }
            }
            checksum += labels[2][3][1].length() + (labels[1][1][0] == null ? 1 : 0);

            int[][][] cube = new int[4][3][5];
            int distinct = 0;
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 3; j++) {
                    cube[i][j][4] = i * 3 + j;
                    if (j > 0 && cube[i][j] != cube[i][j - 1]) {
                        distinct++;
                    }
                }
            }
            checksum += distinct + cube[3][2][4];
            keep[round % keep.length] = cube;
        }
        int kept = 0;
        for (Object o : keep) {
            int[][][] cube = (int[][][]) o;
            kept += cube[3][2][4] + cube.length + cube[0].length + cube[0][0].length;
        }
        System.out.println(checksum);
        System.out.println(kept);
    }
}
