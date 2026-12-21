// Runs the CD benchmark once at problem size 10. The benchmark checks its own result.

public final class RunCD {
    public static void main(String[] args) {
        boolean verified = new CD().innerBenchmarkLoop(10);
        System.out.println("CD 10: " + (verified ? "verified" : "wrong result"));
    }
}
