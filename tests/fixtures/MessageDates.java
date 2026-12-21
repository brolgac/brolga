import java.text.AttributedCharacterIterator;
import java.text.CharacterIterator;
import java.text.DateFormat;
import java.text.MessageFormat;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.function.Supplier;

// MessageFormat date and time elements, with patterns built at run time, so every call takes the
// entry that builds date subformats: each style and a custom pattern in the root locale, English
// and US English, formatting a Date and a Long, the pattern written back, a parse round trip, the
// subformat's class, a plain {0} given a Date, the errors, toPattern for date formats set by hand,
// and formatToCharacterIterator's fields. A custom pattern keeps its blanks. Run with TZ=America/Los_Angeles. Root-locale zone names, and the locales DateFormat has no
// data for, are DateFormat's own limits (tests/status/features.toml) and are left out.
public class MessageDates {
    static void show(String label, Supplier<Object> step) {
        Object result;
        try {
            result = step.get();
            if (result instanceof Object[] array) {
                result = Arrays.toString(array);
            }
        } catch (RuntimeException e) {
            result = "threw " + e.getClass().getName() + ": " + e.getMessage();
        }
        System.out.println(label + " = " + result);
    }

    /** The text and each run's attributes, sorted by name. */
    static String runs(AttributedCharacterIterator it) {
        StringBuilder out = new StringBuilder();
        for (char c = it.first(); c != CharacterIterator.DONE; c = it.next()) {
            out.append(c);
        }
        it.first();
        while (it.getIndex() != it.getEndIndex()) {
            Map<String, Object> attributes = new TreeMap<>();
            it.getAttributes().forEach((key, value) -> attributes.put(key.toString(), value));
            out.append(" ").append(it.getRunStart()).append("-").append(it.getRunLimit()).append(attributes);
            it.setIndex(it.getRunLimit());
        }
        return out.toString();
    }

    public static void main(String[] args) {
        Date date = new Date(1234567890123L);
        String[] styles = {"", ",short", ",medium", ",long", ",full", ",yyyy-MM-dd HH:mm", ", SHORT ", ",Full", ", yyyy MM ", ",HH:mm ", ",  "};
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.US}) {
            for (String type : new String[] {"date", "time", " TIME "}) {
                for (String style : styles) {
                    boolean zoneName = type.trim().equalsIgnoreCase("time")
                            && (style.equalsIgnoreCase(",long") || style.equalsIgnoreCase(",full"));
                    if (locale == Locale.ROOT && zoneName) {
                        continue;
                    }
                    String pattern = "at {0," + type + style + "}!";
                    String label = locale + " " + pattern;
                    MessageFormat format = new MessageFormat(pattern, locale);
                    show(label, () -> format.format(new Object[] {date}));
                    show(label + " long", () -> format.format(new Object[] {1234567890123L}));
                    show(label + " pattern", format::toPattern);
                    show(label + " parse", () -> {
                        Object[] parsed = format.parse(format.format(new Object[] {date}), new ParsePosition(0));
                        return ((Date) parsed[0]).getTime();
                    });
                    show(label + " class", () -> format.getFormats()[0].getClass().getName());
                }
            }
        }
        String plain = args.length > 0 ? args[0] : "{0} then {1}";
        show("plain date", () -> MessageFormat.format(plain, date, "x"));
        show("plain date en", () -> new MessageFormat(plain, Locale.ENGLISH).format(new Object[] {date, 2}));
        String element = args.length > 0 ? args[0] : "{0,date}";
        show("string argument", () -> MessageFormat.format(element, "x"));
        show("null argument", () -> MessageFormat.format(element, (Object) null));
        show("calendar argument", () -> MessageFormat.format(element, Calendar.getInstance()));
        show("bad pattern", () -> new MessageFormat(element.replace("}", ",qqq}")));
        show("parse failure", () -> {
            ParsePosition position = new ParsePosition(0);
            Object parsed = new MessageFormat("at " + element.replace("}", ",short} x")).parse("at 1/2/03 y", position);
            return parsed + " " + position.getIndex() + "/" + position.getErrorIndex();
        });
        show("parse throws", () -> {
            try {
                return new MessageFormat("at " + element).parse("at nothing");
            } catch (java.text.ParseException e) {
                return "ParseException " + e.getMessage() + " " + e.getErrorOffset();
            }
        });
        show("equals", () -> new MessageFormat(element).equals(new MessageFormat(element)));
        show("hashCode", () -> new MessageFormat(element).hashCode() == new MessageFormat(element).hashCode());
        show("quoted", () -> new MessageFormat(element.replace("}", ",'{'yyyy'}'}")).toPattern());
        show("quoted format", () -> new MessageFormat(element.replace("}", ",'{'yyyy'}'}")).format(new Object[] {date}));
        show("nested choice", () -> new MessageFormat(element.replace("{0,date}", "{1,choice,0#none|1#on {0,date,short}}"), Locale.US)
                .format(new Object[] {date, 1}));
        show("time zone", () -> {
            MessageFormat format = new MessageFormat(element.replace("date", "time,HH:mm z"), Locale.ENGLISH);
            ((DateFormat) format.getFormats()[0]).setTimeZone(TimeZone.getTimeZone("UTC"));
            return format.format(new Object[] {date});
        });
        show("set date time", () -> {
            MessageFormat format = new MessageFormat(plain, Locale.US);
            format.setFormat(0, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.US));
            return format.toPattern() + " " + format.format(new Object[] {date, 1});
        });
        show("set simple", () -> {
            MessageFormat format = new MessageFormat(plain, Locale.US);
            format.setFormatByArgumentIndex(1, new SimpleDateFormat("yy", Locale.US));
            return format.toPattern();
        });
        show("set time style", () -> {
            MessageFormat format = new MessageFormat(plain, Locale.US);
            format.setFormats(new java.text.Format[] {DateFormat.getTimeInstance(DateFormat.SHORT, Locale.US),
                    DateFormat.getDateInstance(DateFormat.FULL, Locale.US)});
            return format.toPattern();
        });
        show("applyPattern", () -> {
            MessageFormat format = new MessageFormat(plain, Locale.US);
            format.applyPattern(element.replace("}", ",long}"));
            return format.format(new Object[] {date}) + " " + format.toPattern();
        });
        show("iterator plain", () -> runs(new MessageFormat(plain, Locale.US).formatToCharacterIterator(new Object[] {date, 2})));
        show("iterator styles", () -> runs(new MessageFormat(element.replace("{0,date}",
                "{0,date,yyyy-MM-dd'T'HH:mm:ss.SSS z} {0,time,short} {1,date,long}"), Locale.US)
                .formatToCharacterIterator(new Object[] {date, new Date(0)})));
        show("iterator letters", () -> runs(new SimpleDateFormat("EEE, h a 'lit' k K w W F D G Z X u Y L", Locale.US)
                .formatToCharacterIterator(5L)));
        show("iterator string", () -> runs(new SimpleDateFormat("y").formatToCharacterIterator("s")));
        show("iterator null", () -> runs(new SimpleDateFormat("y").formatToCharacterIterator(null)));
    }
}
