// Gravitational steps of a few bodies in double precision: the floating-point loop whose code
// depends most on the CPU level.
public class OrbitSteps {
    static final int BODIES = 4;

    static double energy(double[] x, double[] y, double[] z, double[] vx, double[] vy, double[] vz,
            double[] mass) {
        double e = 0.0;
        for (int i = 0; i < BODIES; i++) {
            e += 0.5 * mass[i] * (vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i]);
            for (int j = i + 1; j < BODIES; j++) {
                double dx = x[i] - x[j];
                double dy = y[i] - y[j];
                double dz = z[i] - z[j];
                e -= mass[i] * mass[j] / Math.sqrt(dx * dx + dy * dy + dz * dz);
            }
        }
        return e;
    }

    static void step(double[] x, double[] y, double[] z, double[] vx, double[] vy, double[] vz,
            double[] mass, double dt) {
        for (int i = 0; i < BODIES; i++) {
            for (int j = i + 1; j < BODIES; j++) {
                double dx = x[i] - x[j];
                double dy = y[i] - y[j];
                double dz = z[i] - z[j];
                double d2 = dx * dx + dy * dy + dz * dz;
                double scale = dt / (d2 * Math.sqrt(d2));
                vx[i] -= dx * mass[j] * scale;
                vy[i] -= dy * mass[j] * scale;
                vz[i] -= dz * mass[j] * scale;
                vx[j] += dx * mass[i] * scale;
                vy[j] += dy * mass[i] * scale;
                vz[j] += dz * mass[i] * scale;
            }
        }
        for (int i = 0; i < BODIES; i++) {
            x[i] += dt * vx[i];
            y[i] += dt * vy[i];
            z[i] += dt * vz[i];
        }
    }

    public static void main(String[] args) {
        double[] x = {0.0, 3.1, -4.7, 0.9};
        double[] y = {0.0, 1.3, 2.2, -6.4};
        double[] z = {0.0, -0.4, 0.8, 0.3};
        double[] vx = {0.0, -0.21, 0.13, 0.37};
        double[] vy = {0.0, 0.48, -0.36, 0.05};
        double[] vz = {0.0, 0.02, -0.07, 0.11};
        double[] mass = {39.5, 0.04, 0.012, 0.0021};
        System.out.println(energy(x, y, z, vx, vy, vz, mass));
        for (int n = 0; n < 200000; n++) {
            step(x, y, z, vx, vy, vz, mass, 0.001);
        }
        System.out.println(energy(x, y, z, vx, vy, vz, mass));
        System.out.println(x[1] + " " + y[2] + " " + z[3]);
    }
}
