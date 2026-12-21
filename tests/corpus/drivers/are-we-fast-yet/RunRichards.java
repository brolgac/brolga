// Runs the Richards benchmark once at problem size 1. The benchmark checks its own result.

public final class RunRichards {
    public static void main(String[] args) {
        boolean verified = new Richards().innerBenchmarkLoop(1);
        System.out.println("Richards 1: " + (verified ? "verified" : "wrong result"));
    }
}
