public class OptBoundsAndTypes {
    static class Base {
        final int id;

        Base(int id) {
            this.id = id;
        }
    }

    static final class Leaf extends Base {
        final int extra;

        Leaf(int id, int extra) {
            super(id);
            this.extra = extra;
        }
    }

    static final class Unrelated {
        final int k;

        Unrelated(int k) {
            this.k = k;
        }
    }

    static long fillAndSum(int[] arr) {
        for (int i = 0; i < arr.length; i++) {
            arr[i] = (i * 3) + 1;
        }
        long sum = 0;
        for (int i = 0; i < arr.length; i++) {
            sum += arr[i];
        }
        return sum;
    }

    static int noCastNeeded(Object obj) {
        if (obj instanceof Leaf) {
            Leaf leaf = (Leaf) obj;
            return leaf.id + leaf.extra;
        }
        return -1;
    }

    static int exactTypeChecks() {
        Object o = new Leaf(7, 9);
        int a = (o instanceof Base) ? 1 : 0;
        int b = (o instanceof Unrelated) ? 1 : 0;
        Base cast = (Base) o;
        return a * 100 + b * 10 + cast.id;
    }

    public static void main(String[] args) {
        int[] data = new int[512];
        System.out.println(fillAndSum(data));
        System.out.println(noCastNeeded(new Leaf(4, 5)));
        System.out.println(noCastNeeded(new Unrelated(9)));
        System.out.println(exactTypeChecks());

        // Verify out-of-bounds access still throws ArrayIndexOutOfBoundsException.
        try {
            System.out.println(data[512]);
        } catch (ArrayIndexOutOfBoundsException ex) {
            System.out.println("caught-oob");
        }
    }
}
