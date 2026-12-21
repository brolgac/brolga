// Runs the Towers benchmark once at problem size 1. The benchmark checks its own result.

public final class RunTowers {
    public static void main(String[] args) {
        boolean verified = new Towers().innerBenchmarkLoop(1);
        System.out.println("Towers 1: " + (verified ? "verified" : "wrong result"));
    }
}
