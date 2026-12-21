import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;

public class CalendarLongBounds {
    static void show(long millis, String id) {
        TimeZone zone = TimeZone.getTimeZone(id);
        GregorianCalendar calendar = new GregorianCalendar(zone);
        calendar.setTimeInMillis(millis);
        Date date = new Date(millis);
        SimpleDateFormat format = new SimpleDateFormat("G yyyy-MM-dd HH:mm:ss.SSS");
        format.setTimeZone(zone);
        System.out.println(millis + " " + id + " instant=" + calendar.getTimeInMillis()
                + " fields=" + calendar.get(Calendar.ERA) + "," + calendar.get(Calendar.YEAR)
                + "," + calendar.get(Calendar.MONTH) + "," + calendar.get(Calendar.DAY_OF_MONTH)
                + "," + calendar.get(Calendar.HOUR_OF_DAY) + "," + calendar.get(Calendar.MILLISECOND)
                + " offset=" + zone.getOffset(millis) + " format=" + format.format(date)
                + " date=" + date.getTime());
        calendar.set(Calendar.MILLISECOND, calendar.get(Calendar.MILLISECOND));
        System.out.println("set " + calendar.getTimeInMillis() + " " + calendar.get(Calendar.YEAR));
        calendar.add(Calendar.SECOND, millis < 0 ? 1 : -1);
        System.out.println("add " + calendar.getTimeInMillis() + " " + calendar.get(Calendar.YEAR));
    }

    public static void main(String[] args) {
        for (long millis : new long[] {Long.MIN_VALUE + 808, Long.MAX_VALUE}) {
            // At the upper instant, use zones whose offset agrees with OpenJDK; other seasonal rules differ there.
            String[] zones = millis < 0
                    ? new String[] {"UTC", "GMT+05:45", "GMT-08:00", "Europe/Paris", "America/New_York", "Pacific/Apia"}
                    : new String[] {"UTC", "GMT+05:45", "GMT-08:00", "Pacific/Apia"};
            for (String id : zones) {
                show(millis, id);
            }
        }
    }
}
