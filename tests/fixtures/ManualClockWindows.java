// A `Clock` subclass that the program moves by hand drives two pieces of time-dependent logic: a
// sliding-window limiter with a cap on the keys it tracks, and a registry whose entries expire.
// The java.time API reads the same clock through `Instant.now`, `ZonedDateTime.now` and `millis`.

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

public final class ManualClockWindows {
    static final class ManualClock extends Clock {
        private Instant now;
        private final ZoneId zone;

        ManualClock(Instant start, ZoneId zone) {
            this.now = start;
            this.zone = zone;
        }

        void advance(Duration step) {
            now = now.plus(step);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId other) {
            return new ManualClock(now, other);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    // Allows `limit` events per key in any span of `window`, and forgets the least recently used
    // key once more than `maxKeys` are tracked.
    static final class WindowLimiter {
        private final int limit;
        private final Duration window;
        private final Clock clock;
        private final Map<String, Deque<Instant>> events;

        WindowLimiter(int limit, Duration window, Clock clock, int maxKeys) {
            this.limit = limit;
            this.window = window;
            this.clock = clock;
            this.events = new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Deque<Instant>> eldest) {
                    return size() > maxKeys;
                }
            };
        }

        boolean tryAcquire(String key) {
            Instant now = clock.instant();
            Instant start = now.minus(window);
            Deque<Instant> seen = events.computeIfAbsent(key, k -> new ArrayDeque<>());
            while (!seen.isEmpty() && !seen.peekFirst().isAfter(start)) {
                seen.removeFirst();
            }
            if (seen.size() >= limit) {
                return false;
            }
            seen.addLast(now);
            return true;
        }

        Duration retryAfter(String key) {
            Deque<Instant> seen = events.get(key);
            if (seen == null || seen.size() < limit) {
                return Duration.ZERO;
            }
            return Duration.between(clock.instant(), seen.peekFirst().plus(window));
        }

        String keys() {
            return String.join(",", events.keySet());
        }
    }

    // Holds values until their time to live passes. Reads drop an expired entry; `sweep` drops
    // all of them and says how many went.
    static final class ExpiringRegistry {
        private final Clock clock;
        private final Map<String, Instant> expiries = new TreeMap<>();
        private final Map<String, String> values = new TreeMap<>();

        ExpiringRegistry(Clock clock) {
            this.clock = clock;
        }

        void put(String key, String value, Duration ttl) {
            expiries.put(key, clock.instant().plus(ttl));
            values.put(key, value);
        }

        String take(String key) {
            Instant expiry = expiries.get(key);
            if (expiry == null) {
                return "missing";
            }
            expiries.remove(key);
            String value = values.remove(key);
            return clock.instant().isBefore(expiry) ? value : "expired";
        }

        int sweep() {
            Instant now = clock.instant();
            int removed = 0;
            for (Iterator<Map.Entry<String, Instant>> it = expiries.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Instant> e = it.next();
                if (!now.isBefore(e.getValue())) {
                    it.remove();
                    values.remove(e.getKey());
                    removed++;
                }
            }
            return removed;
        }

        String state() {
            StringBuilder text = new StringBuilder();
            for (Map.Entry<String, Instant> e : expiries.entrySet()) {
                text.append(e.getKey()).append('@')
                        .append(Duration.between(clock.instant(), e.getValue())).append(' ');
            }
            return text.toString().strip();
        }
    }

    public static void main(String[] args) {
        ManualClock clock = new ManualClock(Instant.parse("2026-03-29T00:59:58.250Z"), ZoneId.of("Europe/Berlin"));
        System.out.println("now " + Instant.now(clock) + " millis " + clock.millis());
        System.out.println("zoned " + ZonedDateTime.now(clock));
        clock.advance(Duration.ofSeconds(2));
        System.out.println("after the change " + ZonedDateTime.now(clock) + " local " + LocalDateTime.now(clock));
        Clock utc = clock.withZone(ZoneOffset.UTC);
        System.out.println("utc " + ZonedDateTime.now(utc) + " " + utc.getZone());

        WindowLimiter limiter = new WindowLimiter(3, Duration.ofSeconds(10), clock, 2);
        String[] keys = {"a", "a", "b", "a", "a", "c", "b", "a", "a", "a"};
        for (int round = 0; round < 4; round++) {
            StringBuilder line = new StringBuilder("round " + round + ":");
            for (String key : keys) {
                line.append(' ').append(key).append(limiter.tryAcquire(key) ? '+' : '-');
                clock.advance(Duration.ofMillis(400));
            }
            System.out.println(line + " keys " + limiter.keys() + " retry a " + limiter.retryAfter("a"));
            clock.advance(Duration.ofSeconds(round * 3L));
        }

        ExpiringRegistry registry = new ExpiringRegistry(clock);
        registry.put("login-1", "state-1", Duration.ofMinutes(5));
        registry.put("login-2", "state-2", Duration.ofSeconds(30));
        registry.put("login-3", "state-3", Duration.ofMillis(1500));
        System.out.println("registry " + registry.state());
        clock.advance(Duration.ofSeconds(1));
        System.out.println("take login-3 " + registry.take("login-3"));
        clock.advance(Duration.ofSeconds(30));
        System.out.println("registry " + registry.state());
        System.out.println("take login-2 " + registry.take("login-2"));
        System.out.println("take login-2 again " + registry.take("login-2"));
        registry.put("login-4", "state-4", Duration.ofSeconds(-1));
        clock.advance(Duration.ofMinutes(4).plusSeconds(28));
        System.out.println("swept " + registry.sweep() + " left " + registry.state());
        clock.advance(Duration.ofSeconds(1));
        System.out.println("swept " + registry.sweep() + " left [" + registry.state() + "]");
        System.out.println("end " + clock.instant() + " " + Duration.between(Instant.EPOCH, clock.instant()).toDays());
    }
}
