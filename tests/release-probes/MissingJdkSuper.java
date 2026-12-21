public class MissingJdkSuper {
    static class Pool extends java.util.concurrent.ForkJoinPool {}
    public static void main(String[] args) { System.out.println(new Pool().hashCode()); }
}
