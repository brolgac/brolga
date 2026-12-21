import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class ZoneState {
    static void show(Exception e) {
        String message = e.getMessage();
        if (e instanceof NullPointerException && message != null && message.startsWith("Cannot ")) {
            System.out.println(e.getClass().getName());
        } else {
            System.out.println(e);
        }
    }

    public static void main(String[] args) {
        var utc = TimeZone.getTimeZone("UTC");
        var c = Calendar.getInstance(utc,Locale.US);
        c.setLenient(false);
        for (long n : new long[]{0,1,1700000000000L}) {
            c.setTimeInMillis(n);
            c.set(Calendar.ZONE_OFFSET,3600000);
            long now = c.getTimeInMillis();
            c.setTimeInMillis(now);
            System.out.println(c.get(Calendar.HOUR_OF_DAY)+" "+c.get(Calendar.ZONE_OFFSET));
            c.setTimeZone(TimeZone.getTimeZone("GMT-08:00"));
            c.set(Calendar.MINUTE,5);
            System.out.println(c.getTimeInMillis()+" "+c.get(Calendar.HOUR_OF_DAY));
            c.set(Calendar.MONTH,13);
            try { System.out.println(c.getTimeInMillis()); } catch(Exception e) { show(e); }
            c.setTimeInMillis(n);
            c.setTimeZone(null);
            try { System.out.println(c.get(Calendar.HOUR_OF_DAY)); } catch(Exception e) { show(e); }
            c.setTimeZone(utc);
            System.out.println(c.get(Calendar.HOUR_OF_DAY));
        }
        var fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US);
        fmt.setLenient(false);
        fmt.setTimeZone(utc);
        for (String s : new String[]{"2024-02-29 00:00 PST","2024-02-30 00:00 EST","2024-02-29 23:59 +2359","2024-02-29 23:59 GMT+24:00","","2024-02-29 00:00 GMT","2024-07-01 12:00 PST"}) {
            var pos = new ParsePosition(0);
            Date date = fmt.parse(s,pos);
            System.out.println(s+" "+(date==null?"fail":Long.toString(date.getTime()))+" "+pos.getIndex()+" "+pos.getErrorIndex()+" "+fmt.getTimeZone().getID());
        }
        for (Object o : new Object[]{new Date(0),Long.valueOf(-1),"bad",null,new Date(1700000000000L)}) {
            try {
                var it = fmt.formatToCharacterIterator(o);
                for(int i=0;i<it.getEndIndex();i++) System.out.print(it.setIndex(i)+"/"+it.getRunLimit()+" ");
                System.out.println();
            } catch(Exception e) { show(e); }
        }
    }
}
