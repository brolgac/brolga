class Members {
    String instance() { return "old"; }
    static String fixed() { return "old"; }
    int field = 1;
    static int shared = 2;
}

class Calls {
    static String instanceNowStaticPrivate() { return new Members().instance(); }
    static String staticNowInstancePrivate() { return Members.fixed(); }
    static String fieldNowStaticPrivate() { return "" + new Members().field; }
    static String staticFieldNowPrivate() { return "" + Members.shared; }
    static String classNowHiddenInterface() { return other.Open.go(); }
    static String methodNowPackageElsewhere() { return other.Wide.go(); }
    static String fieldNowPackageElsewhere() { return "" + other.Wide.value; }
    static String classNowHidden() { return other.Narrowed.go(); }
    static String nestedFlagCleared() { return other.Nest.Open.go(); }
}
