// Runs the Havlak benchmark (loop recognition over graphs held in the suite's own collections) at
// the given problem size, which must be one it can verify: 1, 15, 150 or 1500.

public final class RunHavlakLoop {
    public static void main(String[] args) {
        int size = Integer.parseInt(args[0]);
        boolean verified = new Havlak().innerBenchmarkLoop(size);
        System.out.println("Havlak " + size + ": " + (verified ? "verified" : "wrong result"));
    }
}
