/**
 * A stand-in for compiling {@code CheckModeGaps}. The tests replace its class file with one whose
 * {@code run} uses a {@code jsr} subroutine, which the frontend rejects.
 */
public class LegacySubroutine {
    public static int run(int x) {
        return x;
    }
}
