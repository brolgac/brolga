import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.function.Supplier;

// InstantSource: its factories, default methods, the clocks they return, and Clock.tickMillis.
public class TimeInstantSource {
    static final Instant I = Instant.parse("2024-03-05T10:15:30.123456789Z");

    static void show(String label, Supplier<Object> step) {
        try {
            Object value = step.get();
            System.out.println(label + ": " + value + (value == null ? "" : " [" + value.getClass().getName() + "]"));
        } catch (RuntimeException e) {
            String message = e.getMessage();
            boolean helpful = e instanceof NullPointerException && (message == null || message.startsWith("Cannot invoke"));
            System.out.println(label + ": threw " + e.getClass().getName() + (helpful ? "" : ": " + message));
        }
    }

    static class Custom implements InstantSource {
        public Instant instant() {
            return I;
        }

        public String toString() {
            return "Custom";
        }
    }

    public static void main(String[] args) {
        InstantSource fixed = InstantSource.fixed(I);
        show("fixed", () -> fixed);
        show("fixed.instant", fixed::instant);
        show("fixed.millis", fixed::millis);
        show("fixed.withZone", () -> fixed.withZone(ZoneId.of("Europe/Paris")));
        show("fixed equals fixed", () -> fixed.equals(InstantSource.fixed(I)));
        show("fixed equals clock", () -> fixed.equals(Clock.fixed(I, ZoneOffset.UTC)));
        show("clock equals fixed", () -> Clock.fixed(I, ZoneOffset.UTC).equals(fixed));
        show("fixed hash", () -> fixed.hashCode() == InstantSource.fixed(I).hashCode());
        show("fixed null", () -> InstantSource.fixed(null));

        InstantSource system = InstantSource.system();
        long now = System.currentTimeMillis();
        show("system", () -> system);
        show("system equals", () -> system.equals(InstantSource.system()) + " " + system.equals(Clock.systemUTC())
                + " " + system.equals(null) + " " + system.equals("x"));
        show("system hash", () -> system.hashCode() == InstantSource.system().hashCode());
        show("system withZone", () -> system.withZone(ZoneOffset.ofHours(2)));
        show("system withZone null", () -> system.withZone(null));
        show("system millis", () -> Math.abs(system.millis() - now) < 10000);
        show("system instant", () -> Math.abs(system.instant().toEpochMilli() - now) < 10000);
        show("system serializable", () -> system instanceof java.io.Serializable);

        show("offset", () -> InstantSource.offset(fixed, Duration.ofHours(1)));
        show("offset.instant", () -> InstantSource.offset(fixed, Duration.ofHours(1)).instant());
        show("offset zero", () -> InstantSource.offset(fixed, Duration.ZERO) == fixed);
        show("offset zero clock", () -> InstantSource.offset(Clock.fixed(I, ZoneOffset.UTC), Duration.ZERO));
        show("offset zero zoned clock", () -> InstantSource.offset(Clock.fixed(I, ZoneId.of("Asia/Tokyo")), Duration.ZERO));
        show("offset zoned clock", () -> InstantSource.offset(Clock.fixed(I, ZoneId.of("Asia/Tokyo")), Duration.ofSeconds(1)));
        show("offset null source", () -> InstantSource.offset(null, Duration.ZERO));
        show("offset null duration", () -> InstantSource.offset(fixed, null));

        show("tick", () -> InstantSource.tick(fixed, Duration.ofSeconds(1)));
        show("tick.instant", () -> InstantSource.tick(fixed, Duration.ofSeconds(1)).instant());
        show("tick nano", () -> InstantSource.tick(fixed, Duration.ofNanos(1)) == fixed);
        show("tick zero", () -> InstantSource.tick(fixed, Duration.ZERO) == fixed);
        show("tick zoned clock", () -> InstantSource.tick(Clock.fixed(I, ZoneId.of("Asia/Tokyo")), Duration.ofSeconds(1)));
        show("tick zero zoned clock", () -> InstantSource.tick(Clock.fixed(I, ZoneId.of("Asia/Tokyo")), Duration.ZERO));
        show("tick millis multiple", () -> InstantSource.tick(fixed, Duration.ofMillis(1500)).instant());
        show("tick negative", () -> InstantSource.tick(fixed, Duration.ofSeconds(-1)));
        show("tick invalid", () -> InstantSource.tick(fixed, Duration.ofNanos(7)));
        show("tick overflow", () -> InstantSource.tick(fixed, Duration.ofSeconds(Long.MAX_VALUE)));
        show("tick null source", () -> InstantSource.tick(null, Duration.ZERO));
        show("tick null duration", () -> InstantSource.tick(fixed, null));

        InstantSource custom = new Custom();
        show("custom millis", custom::millis);
        InstantSource sourceClock = custom.withZone(ZoneOffset.UTC);
        show("custom withZone", () -> sourceClock);
        show("custom withZone.instant", sourceClock::instant);
        show("custom withZone.millis", sourceClock::millis);
        show("custom withZone zone", () -> custom.withZone(ZoneId.of("Asia/Tokyo")).getZone());
        show("custom withZone equals", () -> custom.withZone(ZoneOffset.UTC).equals(custom.withZone(ZoneOffset.UTC)));
        show("custom withZone equals other zone", () -> custom.withZone(ZoneOffset.UTC).equals(custom.withZone(ZoneOffset.MAX)));
        show("custom withZone equals other source", () -> custom.withZone(ZoneOffset.UTC).equals(new Custom().withZone(ZoneOffset.UTC)));
        show("custom withZone hash", () -> custom.withZone(ZoneOffset.UTC).hashCode() == custom.withZone(ZoneOffset.UTC).hashCode());
        show("custom withZone rezone", () -> ((Clock) sourceClock).withZone(ZoneId.of("Asia/Tokyo")));
        show("custom withZone null", () -> custom.withZone(null));
        show("custom withZone serializable", () -> sourceClock instanceof java.io.Serializable);
        show("custom tick", () -> InstantSource.tick(custom, Duration.ofSeconds(1)));
        show("custom offset", () -> InstantSource.offset(custom, Duration.ofSeconds(1)));
        show("custom offset.instant", () -> InstantSource.offset(custom, Duration.ofSeconds(1)).instant());
        show("custom offset zero", () -> InstantSource.offset(custom, Duration.ZERO));
        show("custom tick zero", () -> InstantSource.tick(custom, Duration.ZERO));

        Clock clock = Clock.fixed(I, ZoneOffset.UTC);
        InstantSource asSource = clock;
        show("clock as source withZone", () -> asSource.withZone(ZoneId.of("Asia/Tokyo")));
        show("clock as source millis", asSource::millis);
        show("tick of clock", () -> InstantSource.tick(clock, Duration.ofSeconds(1)));
        show("offset of clock", () -> InstantSource.offset(clock, Duration.ofSeconds(1)));

        show("tickMillis", () -> Clock.tickMillis(ZoneOffset.UTC));
        show("tickMillis zone", () -> Clock.tickMillis(ZoneId.of("Europe/Paris")).getZone());
        show("tickMillis null", () -> Clock.tickMillis(null));
        show("tickMillis ticks", () -> Clock.tickMillis(ZoneOffset.UTC).instant().getNano() % 1_000_000);
        show("tickSeconds", () -> Clock.tickSeconds(ZoneOffset.UTC));
        show("tickMinutes", () -> Clock.tickMinutes(ZoneOffset.UTC));
        show("system clocks", () -> Clock.system(ZoneId.of("Europe/Paris")) + " " + Clock.systemUTC());
    }
}
