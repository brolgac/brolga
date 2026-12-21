// Runs the DeltaBlue benchmark once at problem size 100. The benchmark checks its own result.

public final class RunDeltaBlue {
    public static void main(String[] args) {
        boolean verified = new DeltaBlue().innerBenchmarkLoop(100);
        System.out.println("DeltaBlue 100: " + (verified ? "verified" : "wrong result"));
    }
}
