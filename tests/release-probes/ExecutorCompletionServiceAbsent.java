public class ExecutorCompletionServiceAbsent {
    public static void main(String[] args) {
        new java.util.concurrent.ExecutorCompletionService<Object>(Runnable::run);
    }
}
