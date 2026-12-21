import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Which short name Date.toString asks a program's own TimeZone for. */
public class DateZoneDaylight {
    static final int HOUR = 3_600_000;

    /** Offsets and inDaylightTime are set apart, so the output shows which one decides. */
    static class Fixed extends TimeZone {
        private int raw;
        private final int offset;
        private final boolean inDaylight;

        Fixed(int raw, int offset, boolean inDaylight) {
            this.raw = raw;
            this.offset = offset;
            this.inDaylight = inDaylight;
            setID("Test/Fixed");
        }

        @Override
        public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
            return offset;
        }

        @Override
        public int getOffset(long date) {
            return offset;
        }

        @Override
        public void setRawOffset(int millis) {
            raw = millis;
        }

        @Override
        public int getRawOffset() {
            return raw;
        }

        @Override
        public boolean useDaylightTime() {
            return true;
        }

        @Override
        public boolean inDaylightTime(Date date) {
            return inDaylight;
        }

        @Override
        public String getDisplayName(boolean daylight, int style, Locale locale) {
            return (daylight ? "DAY" : "STD") + style + locale;
        }
    }

    /** The inherited getOffset(long) reads inDaylightTime. */
    static final class Inherited extends TimeZone {
        private final boolean inDaylight;
        private final int savings;

        Inherited(boolean inDaylight, int savings) {
            this.inDaylight = inDaylight;
            this.savings = savings;
            setID("Test/Inherited");
        }

        @Override
        public int getOffset(int era, int year, int month, int day, int dayOfWeek, int milliseconds) {
            return 0;
        }

        @Override
        public void setRawOffset(int millis) {
        }

        @Override
        public int getRawOffset() {
            return HOUR;
        }

        @Override
        public int getDSTSavings() {
            return savings;
        }

        @Override
        public boolean useDaylightTime() {
            return savings != 0;
        }

        @Override
        public boolean inDaylightTime(Date date) {
            return inDaylight;
        }

        @Override
        public String getDisplayName(boolean daylight, int style, Locale locale) {
            return daylight ? "DAY" : "STD";
        }
    }

    public static void main(String[] args) {
        for (int raw = 0; raw <= 1; raw++) {
            for (int offset = 0; offset <= 2; offset++) {
                for (boolean inDaylight : new boolean[] {false, true}) {
                    TimeZone.setDefault(new Fixed(raw * HOUR, offset * HOUR, inDaylight));
                    System.out.println(raw + " " + offset + " " + inDaylight + " " + new Date(0));
                }
            }
        }
        for (boolean inDaylight : new boolean[] {false, true}) {
            for (int savings = 0; savings <= 1; savings++) {
                TimeZone.setDefault(new Inherited(inDaylight, savings * HOUR));
                System.out.println(inDaylight + " " + savings + " " + new Date(0));
            }
        }
        // A region zone keeps its own answer where its standard offset was once different.
        for (String id : new String[] {"Europe/London", "Europe/Dublin", "Asia/Singapore", "GMT+05:30"}) {
            TimeZone.setDefault(TimeZone.getTimeZone(id));
            System.out.println(id + " | " + new Date(0) + " | " + new Date(180L * 86_400_000) + " | "
                    + new Date(1_600_000_000_000L));
        }
    }
}
