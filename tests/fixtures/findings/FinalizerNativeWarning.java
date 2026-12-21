public class FinalizerNativeWarning {
    static class Native {
        @Override protected native void finalize();
    }
    public static void main(String[] args) {
        new Native();
        System.out.println("done");
    }
}
