// Runs the Sieve benchmark once at problem size 1. The benchmark checks its own result.

public final class RunSieve {
    public static void main(String[] args) {
        boolean verified = new Sieve().innerBenchmarkLoop(1);
        System.out.println("Sieve 1: " + (verified ? "verified" : "wrong result"));
    }
}
