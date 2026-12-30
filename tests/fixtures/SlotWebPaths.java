import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class SlotWebPaths {
    static int read(Iterator<Integer> it) {
        int sum = 0;
        while (it.hasNext()) sum += it.next();
        return sum;
    }

    static int choices(boolean second, int rounds) {
        List<Integer> a = new ArrayList<>();
        List<Integer> b = new ArrayList<>();
        a.add(3);
        b.add(17);
        Iterator<Integer> it = a.iterator();
        if (second) it = b.iterator();
        int sum = read(it);
        for (int i = 0; i < rounds; i++) {
            it = (i % 2 == 0 ? a : b).iterator();
            sum += read(it);
        }
        try {
            it = a.iterator();
            if (second) throw new IllegalArgumentException();
            sum += read(it);
        } catch (IllegalArgumentException e) {
            sum += read(it);
            it = b.iterator();
            sum += read(it);
        }
        return sum;
    }

    static Object parameter(Object value, boolean overwrite) {
        if (overwrite) value = new StringBuilder("changed");
        return value;
    }

    static long kinds(boolean branch) {
        long sum = 0;
        {
            long value = branch ? 123456789012L : -3L;
            sum += value;
        }
        {
            double value = branch ? -0.0 : 9.25;
            sum += Double.doubleToRawLongBits(value);
        }
        {
            Object value = parameter("kept", branch);
            sum += value.toString().length();
        }
        return sum;
    }

    static int reused(int rounds) {
        List<Integer> a = new ArrayList<>();
        a.add(5);
        a.add(8);
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            Integer value = a.get(i % a.size());
            sum += value;
        }
        for (Integer value : a) sum += value;
        return sum;
    }

    static StackTraceElement trace(Object value) {
        value = parameter(value, true);
        try {
            throw new IllegalStateException(value.toString());
        } catch (IllegalStateException e) {
            return e.getStackTrace()[0];
        }
    }

    public static void main(String[] args) {
        for (boolean branch : new boolean[] {false, true}) {
            for (int rounds : new int[] {0, 1, 4}) {
                System.out.println(choices(branch, rounds));
                System.out.println(reused(rounds));
            }
            System.out.println(kinds(branch));
            System.out.println(parameter("original", branch));
            System.out.println(trace("trace"));
        }
    }
}
