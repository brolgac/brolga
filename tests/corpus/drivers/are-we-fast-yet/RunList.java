// Runs the List benchmark once at problem size 1. The benchmark checks its own result.

public final class RunList {
    public static void main(String[] args) {
        boolean verified = new List().innerBenchmarkLoop(1);
        System.out.println("List 1: " + (verified ? "verified" : "wrong result"));
    }
}
