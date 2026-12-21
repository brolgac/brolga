// Runs the Storage benchmark (allocation of nested arrays) for the given number of iterations.
// The benchmark checks its own result.

public final class RunStorageLoop {
    public static void main(String[] args) {
        int iterations = Integer.parseInt(args[0]);
        boolean verified = new Storage().innerBenchmarkLoop(iterations);
        System.out.println("Storage " + iterations + ": " + (verified ? "verified" : "wrong result"));
    }
}
