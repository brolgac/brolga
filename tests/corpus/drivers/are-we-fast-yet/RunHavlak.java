// Runs the Havlak benchmark once at problem size 1. The benchmark checks its own result.

public final class RunHavlak {
    public static void main(String[] args) {
        boolean verified = new Havlak().innerBenchmarkLoop(1);
        System.out.println("Havlak 1: " + (verified ? "verified" : "wrong result"));
    }
}
