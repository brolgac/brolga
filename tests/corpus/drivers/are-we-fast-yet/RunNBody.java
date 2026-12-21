// Runs the NBody benchmark once at problem size 250000. The benchmark checks its own result.

public final class RunNBody {
    public static void main(String[] args) {
        boolean verified = new NBody().innerBenchmarkLoop(250000);
        System.out.println("NBody 250000: " + (verified ? "verified" : "wrong result"));
    }
}
