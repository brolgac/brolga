public class FinalizerNoWarning {
    static class Empty {
        @Override protected void finalize() {}
    }
    static class Unused {
        @Override protected void finalize() { System.out.println("never"); }
    }
    static class OtherSignature {
        protected void finalize(int value) { System.out.println(value); }
    }
    public static void main(String[] args) {
        new Empty();
        new OtherSignature();
        System.out.println("done");
    }
}
