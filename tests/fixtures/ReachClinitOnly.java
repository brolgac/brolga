// `Table.build` runs only from `Table`'s static initializer, `Base.seed` only from the
// initializer of a superclass, and `Holder.make` only from an initializer that a static field
// read triggers. `Item` checks which supertypes `new` initializes (JVMS 5.5): its superclass
// and its superinterface with a default method, but not its superinterface without one.

class Table {
    static final int[] SQUARES = build(8);

    static int[] build(int n) {
        int[] t = new int[n];
        for (int i = 0; i < n; i++) {
            t[i] = i * i;
        }
        return t;
    }

    static int lookup(int i) {
        return SQUARES[i];
    }
}

class Base {
    static final int SEED = seed();

    static int seed() {
        return 17 * 3;
    }

    int value() {
        return SEED;
    }
}

class Derived extends Base {
    int value() {
        return super.value() + 1;
    }
}

class Holder {
    static final String NAME = make("holder");

    static String make(String s) {
        return s + "#" + s.length();
    }
}

class Registry {
    static int count;

    static int bump(int n) {
        count += n;
        return count;
    }
}

class Parent {
    static {
        Registry.bump(10);
    }
}

interface Tagged {
    int TAG = Registry.bump(100);
}

interface Defaulted {
    int D = Registry.bump(1000);

    default int d() {
        return 1;
    }
}

class Item extends Parent implements Tagged, Defaulted {
}

public class ReachClinitOnly {
    public static void main(String[] args) {
        System.out.println(Table.lookup(5));
        System.out.println(new Derived().value());
        System.out.println(Holder.NAME);
        System.out.println(new Item().d() + Registry.count);
    }
}
