public class ControlFlow {
    static int tableSwitchTest(int x) {
        switch (x) {
            case 0: return 10;
            case 1: return 20;
            case 2: return 30;
            case 3: return 40;
            default: return -1;
        }
    }

    static int lookupSwitchTest(int x) {
        switch (x) {
            case -100: return 1;
            case 0: return 2;
            case 42: return 3;
            case 10000: return 4;
            default: return 99;
        }
    }

    // Exercises non-empty operand stack values merging across basic-block boundaries.
    static int ternaryAndShortCircuit(int a, int b) {
        int pick = (a > b ? a * 2 : b * 3) + (a != 0 && (b / a) > 1 ? 100 : 5);
        boolean flag = (a < 0) || (b > 10 && a < b);
        return flag ? pick : -pick;
    }

    static int doWhileLoop(int n) {
        int acc = 0;
        int i = n;
        do {
            acc += i;
            i--;
        } while (i > 0);
        return acc;
    }

    public static void main(String[] args) {
        for (int i = -1; i <= 4; i++) {
            System.out.println(tableSwitchTest(i));
        }
        System.out.println(lookupSwitchTest(-100));
        System.out.println(lookupSwitchTest(42));
        System.out.println(lookupSwitchTest(10000));
        System.out.println(lookupSwitchTest(7));

        System.out.println(ternaryAndShortCircuit(0, 12));
        System.out.println(ternaryAndShortCircuit(3, 12));
        System.out.println(ternaryAndShortCircuit(5, 4));
        System.out.println(doWhileLoop(10));
        System.out.println(doWhileLoop(0));
    }
}
