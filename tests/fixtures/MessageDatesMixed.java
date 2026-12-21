import java.text.ChoiceFormat;
import java.text.Format;
import java.text.MessageFormat;
import java.util.Date;
import java.util.Locale;

// One program with both constant date-free patterns and date patterns, so date formatting is
// linked and the date-free entries still run. A subformat taken out of, or put into, a message
// built from a date-free pattern can bring a date element back in through a choice pattern. A
// subclass's applyPattern runs for an explicit call and, as on the JVM, not from the constructor.
// A date-free pattern that fails to parse leaves a message whose old elements still format.
// Run with TZ=America/Los_Angeles.
public class MessageDatesMixed {
    static class Logged extends MessageFormat {
        Logged(String pattern) {
            super(pattern, Locale.US);
        }

        @Override
        public void applyPattern(String pattern) {
            System.out.println("applyPattern " + pattern);
            super.applyPattern(pattern);
        }
    }

    static void failedPattern(MessageFormat message, Date date) {
        try {
            message.applyPattern("{x}");
        } catch (IllegalArgumentException e) {
            System.out.println("bad pattern");
        }
        message.toPattern();
        message.format(new Object[] {1, date});
        System.out.println("formats after a bad pattern");
    }

    public static void main(String[] args) {
        Date date = new Date(1234567890123L);
        System.out.println(MessageFormat.format("{0} of {1,number}", "one", 2));
        System.out.println(new MessageFormat("{0,date,long} at {0,time,short}", Locale.US).format(new Object[] {date}));
        System.out.println(MessageFormat.format("{0,choice,0#none|1#{1,date,yyyy}}", 1, date));

        MessageFormat taken = new MessageFormat("{0,choice,0#none|1#some}", Locale.US);
        Format[] formats = taken.getFormats();
        ((ChoiceFormat) formats[0]).applyPattern("0#none|1#on {1,date,short}");
        System.out.println(taken.format(new Object[] {1, date}));

        MessageFormat given = new MessageFormat("{0} {1}", Locale.US);
        given.setFormat(0, new ChoiceFormat("0#none|1#at {1,time,HH:mm}"));
        System.out.println(given.format(new Object[] {1, date}));

        MessageFormat byIndex = new MessageFormat("{0}", Locale.US);
        byIndex.setFormatByArgumentIndex(0, new ChoiceFormat("1#{1,date,MMM d}"));
        System.out.println(byIndex.format(new Object[] {1, date}));

        // The JVM empties a message whose new pattern fails to parse, and brolga keeps the old
        // elements, a difference older than date elements; so only the outcome is printed.
        MessageFormat failed = new MessageFormat("{0}", Locale.US);
        failed.setFormat(0, new ChoiceFormat("0#none|1#at {1,date,yyyy}"));
        failedPattern(failed, date);
        failedPattern(new MessageFormat(new StringBuilder("{0,choice,0#none|1#at {1,date,yyyy}}").toString(),
                Locale.US), date);

        Logged logged = new Logged("{0} logged");
        System.out.println(logged.format(new Object[] {"x"}));
        logged.applyPattern("{0} again");
        System.out.println(logged.format(new Object[] {"y"}));
    }
}
