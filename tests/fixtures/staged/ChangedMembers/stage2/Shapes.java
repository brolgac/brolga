interface SuperFace {
    static String viaSuper() {
        return "new";
    }
}

interface ClassGone {}

interface NowInterface {
    boolean flag();

    int plus(int a, int b);

    int field = 7;
}

class NowInterfaceMaker {
    static NowInterface make() {
        return new NowInterface() {
            public boolean flag() {
                System.out.println("  flag ran");
                return true;
            }

            public int plus(int a, int b) {
                System.out.println("  plus ran");
                return a + b;
            }
        };
    }
}

class NowClass {
    public String greet() {
        System.out.println("  greet ran");
        return "new";
    }
}

class NowClassMaker {
    static NowClass make() {
        return new NowClass();
    }
}

interface StaticOwnerNowInterface {
    static String hello() {
        System.out.println("  hello ran");
        return "new hello";
    }
}

class StaticOwnerNowClass {
    static String hi() {
        System.out.println("  hi ran");
        return "new hi";
    }
}

class Methods {
    String wasStatic(int x) {
        System.out.println("  wasStatic ran");
        return "new";
    }

    static String wasInstance(int x) {
        System.out.println("  wasInstance ran");
        return "new";
    }
}

interface Face {
    static String wasDefault() {
        System.out.println("  wasDefault ran");
        return "new";
    }

    default String wasStatic() {
        System.out.println("  wasStatic ran");
        return "new";
    }
}

class Parent {
    static String name() {
        System.out.println("  name ran");
        return "new";
    }
}

class Fields {
    int si = 1;
    long sl = 2;
    String sr = "three";
    static int ii = 4;
    static long il = 5;
    static String ir = "six";
}

class LoudMethod {
    static {
        System.out.println("  LoudMethod initialized");
    }

    void poke() {}
}

class LoudField {
    static {
        System.out.println("  LoudField initialized");
    }

    int value = 1;
}
