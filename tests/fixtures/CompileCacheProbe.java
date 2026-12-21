// Two entry classes for the compile cache test, which changes a byte of the printed string.
public class CompileCacheProbe {
    public static void main(String[] args) {
        System.out.println("cache probe");
    }
}

class CompileCacheProbeOther {
    public static void main(String[] args) {
        System.out.println("other entry");
    }
}
