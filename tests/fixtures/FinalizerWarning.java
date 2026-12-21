public class FinalizerWarning {
    static class Parent {
        @Override protected void finalize() { System.out.println("never"); }
    }
    static class Child extends Parent {}
    static class Other {
        @Override protected void finalize() { System.out.println("never"); }
    }
    public static void main(String[] args) {
        new Child();
        new Child();
        System.out.println("done");
    }
}
