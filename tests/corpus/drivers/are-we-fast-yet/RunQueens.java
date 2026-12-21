// Runs the Queens benchmark once at problem size 1. The benchmark checks its own result.

public final class RunQueens {
    public static void main(String[] args) {
        boolean verified = new Queens().innerBenchmarkLoop(1);
        System.out.println("Queens 1: " + (verified ? "verified" : "wrong result"));
    }
}
