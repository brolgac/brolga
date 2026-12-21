// Runs the Json benchmark once at problem size 1. The benchmark checks its own result.

public final class RunJson {
    public static void main(String[] args) {
        boolean verified = new Json().innerBenchmarkLoop(1);
        System.out.println("Json 1: " + (verified ? "verified" : "wrong result"));
    }
}
