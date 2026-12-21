import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
public class StockOrder385 {
    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        for (String pattern : new String[] {"z z", "Z zzzz", "z Z"}) {
            for (String input : new String[] {"GMT PST", "+0200 PDT", "PST GMT", "PDT +0200",
                    "PDT PST", "PST PDT"}) {
                SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
                format.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
                ParsePosition position = new ParsePosition(0);
                Date date = format.parse(input, position);
                System.out.println(pattern + "|" + input + "|" + position.getIndex() + "|"
                        + position.getErrorIndex() + "|" + format.getTimeZone().getID() + "|"
                        + (date == null ? "null" : date.getTime()));
            }
        }
    }
}
