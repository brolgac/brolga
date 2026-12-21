import java.text.AttributedCharacterIterator;
import java.text.MessageFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

// A plain {n} element given a Date formats it with the short date and time styles, as the
// MessageFormat API docs say, though the pattern is a constant with no date element. Run with
// TZ=America/Los_Angeles. formatToCharacterIterator carries the date's fields.
public class MessageDateArgument {
    public static void main(String[] args) {
        Date date = new Date(1234567890123L);
        System.out.println(MessageFormat.format("{0} at {1}", "Ann", date));
        System.out.println(new MessageFormat("{0}", Locale.US).format(new Object[] {date}));
        System.out.println(new MessageFormat("{0}|{1}", Locale.ENGLISH).format(new Object[] {new Date(0), 5}));
        System.out.println(new MessageFormat("{0}", Locale.ROOT).format(new Object[] {date}));
        AttributedCharacterIterator it =
                new MessageFormat("at {0}", Locale.US).formatToCharacterIterator(new Object[] {new Date(0)});
        StringBuilder runs = new StringBuilder();
        while (it.getIndex() != it.getEndIndex()) {
            Map<String, Object> attributes = new TreeMap<>();
            it.getAttributes().forEach((key, value) -> attributes.put(key.toString(), value));
            runs.append(it.getRunStart()).append("-").append(it.getRunLimit()).append(attributes).append(" ");
            it.setIndex(it.getRunLimit());
        }
        System.out.println(runs);
        System.out.println(date.getTime());
    }
}
