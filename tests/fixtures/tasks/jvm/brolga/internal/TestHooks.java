package brolga.internal;

import java.util.Arrays;
import java.util.Objects;

/** The JVM side of the library's {@code TestHooks}, which brolgac backs with a runtime entry. */
public final class TestHooks {
    private TestHooks() {
    }

    public static int yieldThenFill(int[] array, int value) {
        Objects.requireNonNull(array);
        Thread.yield();
        Arrays.fill(array, value);
        int sum = 0;
        for (int v : array) {
            sum += v;
        }
        return sum;
    }
}
