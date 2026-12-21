// Calls that devirtualization turns into direct calls when `TrapCircle` and `TrapCat` are hidden
// from it. An interface call and a virtual call each go to a small method the inliner takes and to
// a large one it leaves as a call. Each wrapper is called inside a `try`, so it is not inlined
// into `main` and is the function a failed check names. The receivers come from an array, so no
// call is devirtualized on an allocation's exact class. Each wrapper rules out a null receiver
// before dispatch, so the small calls can inline in the first round.

interface TrapShape {
    int area();

    int perimeter(int scale);
}

class TrapSquare implements TrapShape {
    public int area() {
        return 4;
    }

    public int perimeter(int scale) {
        int sum = 0;
        for (int i = 0; i < scale; i++) {
            sum += i % 3 == 0 ? 4 : 1;
            sum ^= i << 2;
            sum += i * 7 - 3;
            sum -= i / 2;
        }
        return sum + scale * 4 + (scale >> 1) - (scale & 3) + (scale | 5) - (scale ^ 9);
    }
}

class TrapCircle implements TrapShape {
    public int area() {
        return 3;
    }

    public int perimeter(int scale) {
        return 6 * scale;
    }
}

abstract class TrapAnimal {
    abstract int legs();

    abstract String describe(int times);
}

class TrapDog extends TrapAnimal {
    int legs() {
        return 4;
    }

    String describe(int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) {
            sb.append(i % 2 == 0 ? "woof" : "bark");
            sb.append(i);
            sb.append(',');
            if (sb.length() > 40) {
                sb.setLength(0);
            }
        }
        return sb.toString() + ":" + times + ":" + (times * 3) + ":" + (times % 5);
    }
}

class TrapCat extends TrapAnimal {
    int legs() {
        return 3;
    }

    String describe(int times) {
        return "meow" + times;
    }
}

public class DevirtTrap {
    static final TrapShape[] SHAPES = {new TrapSquare(), new TrapCircle()};
    static final TrapAnimal[] ANIMALS = {new TrapDog(), new TrapCat()};

    static int interfaceSmall(TrapShape s) {
        if (s == null) {
            return -1;
        }
        return s.area();
    }

    static int interfaceLarge(TrapShape s) {
        if (s == null) {
            return -1;
        }
        return s.perimeter(5);
    }

    static int virtualSmall(TrapAnimal a) {
        if (a == null) {
            return -1;
        }
        return a.legs();
    }

    static String virtualLarge(TrapAnimal a) {
        if (a == null) {
            return "none";
        }
        return a.describe(3);
    }

    public static void main(String[] args) {
        // With no argument every call gets the visible class; an argument names the call that
        // gets the hidden one.
        String which = args.length == 0 ? "" : args[0];
        TrapShape square = SHAPES[0];
        TrapShape circle = SHAPES[1];
        TrapAnimal dog = ANIMALS[0];
        TrapAnimal cat = ANIMALS[1];
        try {
            System.out.println(interfaceSmall(which.equals("interface-small") ? circle : square));
            System.out.println(interfaceLarge(which.equals("interface-large") ? circle : square));
            System.out.println(virtualSmall(which.equals("virtual-small") ? cat : dog));
            System.out.println(virtualLarge(which.equals("virtual-large") ? cat : dog));
        } catch (RuntimeException e) {
            System.out.println("unexpected " + e);
        }
    }
}
