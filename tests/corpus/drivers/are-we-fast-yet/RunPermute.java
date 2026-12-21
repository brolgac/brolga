// Runs the Permute benchmark once at problem size 1. The benchmark checks its own result.

public final class RunPermute {
    public static void main(String[] args) {
        boolean verified = new Permute().innerBenchmarkLoop(1);
        System.out.println("Permute 1: " + (verified ? "verified" : "wrong result"));
    }
}
