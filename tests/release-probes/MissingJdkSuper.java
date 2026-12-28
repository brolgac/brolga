public class MissingJdkSuper {
    static class Task extends java.util.concurrent.CountedCompleter<Void> {
        @Override
        public void compute() {}
    }
    public static void main(String[] args) { System.out.println(new Task().hashCode()); }
}
