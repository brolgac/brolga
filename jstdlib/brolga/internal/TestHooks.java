package brolga.internal;

import java.util.Objects;

/** A runtime entry that only the tests call. */
public final class TestHooks {
    private TestHooks() {
    }

    /**
     * Yields, then stores {@code value} into every element of {@code array} and returns their
     * sum. Tests that the runtime roots an argument across a switch when the call is its last
     * use.
     */
    public static int yieldThenFill(int[] array, int value) {
        return yieldThenFill0(Objects.requireNonNull(array), value);
    }

    private static native int yieldThenFill0(int[] array, int value);
}
