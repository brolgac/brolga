package app;

import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Methods for which {@code javac} writes bridges and copies the annotations to them, whose own
 * types they do not fit.
 */
public class Bridges {
    class Inner {}

    static class Holder<H extends @Nullable Object> {}

    static class Narrow<H extends @Nullable Object> extends Holder<H> {}

    interface Source<T extends @Nullable Object> {
        T get();

        void put(T maybeValue, int count);
    }

    /** A bound on a method's own type variable, which a bridge has none of. */
    interface Scheduler {
        <V extends @Nullable Object> Holder<V> schedule(V value);
    }

    static class Scheduling implements Scheduler {
        @Override
        public <V extends @Nullable Object> Narrow<V> schedule(V value) {
            return null;
        }
    }

    /** A type argument's path, on a bridge that returns `Object`. */
    static class Rows implements Source<Map<String, @Nullable Object>> {
        @Override
        public Map<String, @Nullable Object> get() {
            return null;
        }

        @Override
        public void put(Map<String, @Nullable Object> value, int count) {}
    }

    static class Arrays implements Source<@Nullable String[]> {
        @Override
        public @Nullable String[] get() {
            return null;
        }

        @Override
        public void put(@Nullable String[] value, int count) {}
    }

    class Nested implements Source<Bridges.@Nullable Inner> {
        @Override
        public Bridges.@Nullable Inner get() {
            return null;
        }

        @Override
        public void put(Bridges.@Nullable Inner maybeValue, int count) {}
    }

    static class Hidden {
        public <V extends @Nullable Object> @Nullable Map<String, @Nullable V> seen(
                Map<String, @Nullable V> values) {
            return values;
        }
    }

    /** A public class gets a bridge for each public method of a package-private one. */
    public static class Shown extends Hidden {}
}
