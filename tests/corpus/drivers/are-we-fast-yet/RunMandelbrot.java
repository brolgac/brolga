// Runs the Mandelbrot benchmark once at problem size 500. The benchmark checks its own result.

public final class RunMandelbrot {
    public static void main(String[] args) {
        boolean verified = new Mandelbrot().innerBenchmarkLoop(500);
        System.out.println("Mandelbrot 500: " + (verified ? "verified" : "wrong result"));
    }
}
