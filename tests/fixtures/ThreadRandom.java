import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Two threads draw from {@code ThreadLocalRandom}, by turns or one after the other. Without an
 * argument they take turns and only facts that hold on every run are printed. The arguments
 * {@code turns} and {@code alone} also print each thread's draws, which match between the two
 * when the kernel's random bytes are fixed, since each thread has a generator of its own.
 */
public class ThreadRandom {
    private static final int KINDS = 10;

    /** Three rounds of each kind, so a thread draws an odd number of Gaussians. */
    private static final int STEPS = 3 * KINDS;

    static volatile int turn;

    /** Taken on main, and drawn from by the other threads. */
    static final ThreadLocalRandom HELD = ThreadLocalRandom.current();

    static String draw(int step) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (step % KINDS) {
            case 0:
                return "int " + r.nextInt();
            case 1:
                return "bounded " + r.nextInt(1000) + " " + r.nextInt(-5, 5);
            case 2:
                return "long " + r.nextLong() + " " + r.nextLong(1L << 40);
            case 3:
                return "boolean " + r.nextBoolean();
            case 4:
                return "float " + r.nextFloat();
            case 5:
                return "double " + r.nextDouble() + " " + r.nextDouble(2, 3);
            case 6:
                return "gaussian " + r.nextGaussian();
            case 7:
                byte[] bytes = new byte[6];
                r.nextBytes(bytes);
                return "bytes " + Arrays.toString(bytes);
            case 8:
                return "stream " + Arrays.toString(r.ints(3).toArray());
            default:
                return "held " + HELD.nextInt() + " " + HELD.nextGaussian(5, 2);
        }
    }

    static final class Drawer implements Runnable {
        final StringBuilder draws = new StringBuilder();
        private final int place;
        private final boolean byTurns;
        boolean sameObject;
        boolean refusedSeed;

        Drawer(int place, boolean byTurns) {
            this.place = place;
            this.byTurns = byTurns;
        }

        @Override
        public void run() {
            for (int step = 0; step < STEPS; step++) {
                while (byTurns && turn % 2 != place) {
                    Thread.yield();
                }
                draws.append(draw(step)).append('\n');
                turn++;
            }
            sameObject = ThreadLocalRandom.current() == HELD;
            try {
                HELD.setSeed(1);
            } catch (UnsupportedOperationException e) {
                refusedSeed = true;
            }
        }
    }

    public static void main(String[] args) throws InterruptedException {
        String mode = args.length == 0 ? "facts" : args[0];
        boolean byTurns = !mode.equals("alone");
        Drawer first = new Drawer(0, byTurns);
        Drawer second = new Drawer(1, byTurns);
        Thread a = new Thread(first);
        Thread b = Thread.ofVirtual().unstarted(second);
        a.start();
        if (!byTurns) {
            a.join();
        }
        b.start();
        a.join();
        b.join();
        if (!mode.equals("facts")) {
            System.out.print(first.draws);
            System.out.print(second.draws);
        }
        System.out.println("same object " + first.sameObject + " " + second.sameObject);
        System.out.println("setSeed refused " + first.refusedSeed + " " + second.refusedSeed);
        System.out.println("threads differ " + !first.draws.toString().equals(second.draws.toString()));
    }
}
