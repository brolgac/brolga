import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.function.Supplier;

// What this build refuses in SimpleTimeZone and SimpleDateFormat. The JDK answers each call, so
// this is no parity fixture: differential/time.rs pins the messages, and the work that supports a
// call deletes its line. The JDK's own answers are in the transition lists below, which come from
// running this file on a JVM.
public class DateGaps {
    static void show(String label, Supplier<Object> step) {
        try {
            System.out.println(label + ": " + step.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": threw " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    /** The instants in 2024 to 2030 where the offset changes, found by stepping a quarter hour. */
    static String transitions(SimpleTimeZone zone) {
        StringBuilder out = new StringBuilder();
        long from = Date.UTC(124, 0, 1, 0, 0, 0);
        long to = Date.UTC(130, 0, 1, 0, 0, 0);
        int previous = zone.getOffset(from);
        for (long t = from + 900_000; t < to; t += 900_000) {
            int offset = zone.getOffset(t);
            if (offset != previous) {
                out.append(new Date(t).toGMTString()).append("->").append(offset / 3_600_000).append(' ');
                previous = offset;
            }
        }
        return out.toString().trim();
    }

    static SimpleTimeZone marchTo(int month, int day, int dayOfWeek, boolean after) {
        SimpleTimeZone zone = new SimpleTimeZone(0, "Zone");
        zone.setStartRule(Calendar.MARCH, 1, 0, 0);
        zone.setEndRule(month, day, dayOfWeek, 0, after);
        return zone;
    }

    static SimpleTimeZone toJune(int month, int day, int dayOfWeek, boolean after) {
        SimpleTimeZone zone = new SimpleTimeZone(0, "Zone");
        zone.setStartRule(month, day, dayOfWeek, 0, after);
        zone.setEndRule(Calendar.JUNE, 1, 0, 0);
        return zone;
    }

    public static void main(String[] args) {
        show("end on or after December 28", () -> transitions(marchTo(Calendar.DECEMBER, 28, Calendar.MONDAY, true)));
        show("start on or after December 28", () -> transitions(toJune(Calendar.DECEMBER, 28, Calendar.MONDAY, true)));
        show("end on or before January 3", () -> transitions(marchTo(Calendar.JANUARY, 3, Calendar.SATURDAY, false)));
        show("start on or before January 3", () -> transitions(toJune(Calendar.JANUARY, 3, Calendar.SATURDAY, false)));
        show("end on the fifth Friday of December", () -> {
            SimpleTimeZone zone = new SimpleTimeZone(0, "Zone");
            zone.setStartRule(Calendar.MARCH, 1, 0, 0);
            zone.setEndRule(Calendar.DECEMBER, 5, Calendar.FRIDAY, 0);
            return transitions(zone);
        });
        show("end on the fifth Friday from the end of January", () -> {
            SimpleTimeZone zone = new SimpleTimeZone(0, "Zone");
            zone.setStartRule(Calendar.MARCH, 1, 0, 0);
            zone.setEndRule(Calendar.JANUARY, -5, Calendar.FRIDAY, 0);
            return transitions(zone);
        });
        show("constructor with such an end", () -> transitions(new SimpleTimeZone(0, "Zone", Calendar.MARCH, 1, 0, 0,
                Calendar.DECEMBER, 28, -Calendar.MONDAY, 0)));
        show("setNumberFormat to another format", () -> {
            SimpleDateFormat format = new SimpleDateFormat("d", Locale.US);
            NumberFormat digits = NumberFormat.getIntegerInstance(Locale.US);
            digits.setMinimumIntegerDigits(3);
            format.setNumberFormat(digits);
            return format.format(new Date(0));
        });
    }
}
