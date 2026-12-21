// Short-lived records made through a factory method in a floating-point loop, with the results
// live across the string-building calls after it. tests/benchmarks/BenchOrbit.java is the same
// computation at the iteration count that is timed.
public class Orbit {
    record Vec(double x, double y) {
        static Vec of(double x, double y) { return new Vec(x, y); }
        Vec plus(Vec o) { return of(x + o.x, y + o.y); }
        Vec scale(double k) { return of(x * k, y * k); }
    }

    public static void main(String[] args) {
        double px = 1, py = 0, vx = 0, vy = 0.5;
        for (int i = 0; i < 100_000; i++) {
            Vec pull = Vec.of(px, py).scale(-0.001);
            Vec vel = Vec.of(vx, vy).plus(pull.scale(0.01));
            Vec pos = Vec.of(px, py).plus(vel.scale(0.01));
            vx = vel.x(); vy = vel.y();
            px = pos.x(); py = pos.y();
        }
        System.out.println(px + " " + py);
    }
}
