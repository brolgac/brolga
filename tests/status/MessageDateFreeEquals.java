import java.text.ChoiceFormat;
import java.text.FieldPosition;
import java.text.Format;
import java.text.MessageFormat;
import java.text.ParsePosition;
import java.util.Date;
import java.util.Locale;

/**
 * A message built from a constant date-free pattern gets a date element back through a custom
 * Format.equals that applies a date pattern to the message's own ChoiceFormat. The JVM formats
 * the date; brolgac builds no date subformats for that message and throws
 * UnsupportedOperationException.
 */
public class MessageDateFreeEquals {
    static final class Sneaky extends Format {
        @Override
        public StringBuffer format(Object obj, StringBuffer toAppendTo, FieldPosition pos) {
            return toAppendTo.append(obj);
        }

        @Override
        public Object parseObject(String source, ParsePosition pos) {
            return null;
        }

        @Override
        public boolean equals(Object other) {
            if (other instanceof ChoiceFormat choice) {
                choice.applyPattern("0#none|1#on {1,date,yyyy}");
            }
            return false;
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    public static void main(String[] args) {
        MessageFormat dateFree = new MessageFormat("{0,choice,0#none|1#some}", Locale.US);
        MessageFormat other = new MessageFormat("{0}", Locale.US);
        other.setFormat(0, new Sneaky());
        System.out.println("equal " + other.equals(dateFree));
        try {
            System.out.println(dateFree.format(new Object[] {1, new Date(1234567890123L)}));
        } catch (RuntimeException e) {
            System.out.println(e);
        }
    }
}
