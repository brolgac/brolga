class TreeNode {
    int val;
    TreeNode left;
    TreeNode right;

    TreeNode(int val, TreeNode left, TreeNode right) {
        this.val = val;
        this.left = left;
        this.right = right;
    }

    int checksum() {
        int acc = val;
        if (left != null) {
            acc += left.checksum();
        }
        if (right != null) {
            acc -= right.checksum();
        }
        return acc;
    }
}

public class GcStress {
    static TreeNode globalRoot;

    static TreeNode buildTree(int depth, int seed) {
        if (depth == 0) {
            return new TreeNode(seed, null, null);
        }
        // Nested allocations test shadow-stack rooting of intermediate operand-stack values.
        return new TreeNode(
            seed,
            buildTree(depth - 1, seed * 2 + 1),
            buildTree(depth - 1, seed * 2 + 2)
        );
    }

    public static void main(String[] args) {
        TreeNode longLived = buildTree(9, 1);
        globalRoot = buildTree(8, 3);

        long transientSum = 0L;
        for (int round = 0; round < 60; round++) {
            TreeNode temp = buildTree(8, round);
            int[] scratch = new int[512];
            scratch[0] = temp.checksum();
            scratch[511] = round;
            transientSum += (long) scratch[0] + (long) scratch[511];
        }

        System.gc();

        System.out.println(longLived.checksum());
        System.out.println(globalRoot.checksum());
        System.out.println(transientSum);
    }
}
