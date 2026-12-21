// The class path before its second stage. Each type here changes in stage2, and the classes
// compiled against these shapes are not compiled again, so they lack methods javac would demand.

// No superinterface of these classes has a default method.

interface Added {}

class AddedImpl implements Added {}

class AddedSub extends AddedImpl {
    public int m() {
        return 8;
    }
}

abstract class Base {
    int m() {
        return 1;
    }
}

class BaseImpl extends Base {}

interface Dflt {
    default int m() {
        return 1;
    }
}

class DfltImpl implements Dflt {}

interface Vis {}

class VisPkg implements Vis {
    int m() {
        return 5;
    }
}

class VisPriv implements Vis {
    private int m() {
        return 5;
    }
}

class VisStatic implements Vis {
    static int m() {
        return 5;
    }
}

interface Vis2 {}

abstract class Vis2Base implements Vis2 {}

class Vis2Impl extends Vis2Base {
    int m(String[] s, long x) {
        return 6;
    }
}

interface Solo {}

class SoloPkg implements Solo {
    int m() {
        return 9;
    }
}

// A superinterface of each class below has a default method.

interface Left {
    default int k() {
        return 1;
    }
}

interface Right {}

interface RightSub extends Right {}

class Both implements RightSub, Left {}

class BothSub extends Both {}

interface Helper {
    default void help() {}
}

interface Later {}

class LaterImpl implements Later, Helper {}

class LaterSub extends LaterImpl {}

abstract class HelperBase implements Helper {}

class LaterViaSuper extends HelperBase implements Later {}

class LaterPriv implements Later, Helper {
    private int m() {
        return 5;
    }
}

class LaterStatic implements Later, Helper {
    static int m() {
        return 5;
    }
}

class Calls {
    // Resolves to Left.k: Right has no default yet.
    static int viaBoth(Both b) {
        return b.k();
    }
}
