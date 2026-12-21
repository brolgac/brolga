// Runs the Storage benchmark once at problem size 1. The benchmark checks its own result.

public final class RunStorage {
    public static void main(String[] args) {
        boolean verified = new Storage().innerBenchmarkLoop(1);
        System.out.println("Storage 1: " + (verified ? "verified" : "wrong result"));
    }
}
