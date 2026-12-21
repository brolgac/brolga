// Runs the Bounce benchmark once at problem size 1. The benchmark checks its own result.

public final class RunBounce {
    public static void main(String[] args) {
        boolean verified = new Bounce().innerBenchmarkLoop(1);
        System.out.println("Bounce 1: " + (verified ? "verified" : "wrong result"));
    }
}
