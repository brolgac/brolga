import java.nio.file.attribute.FileTime;
import java.util.concurrent.TimeUnit;

public class FileTime412 {
    public static void main(String[] args) {
        long[] values = {Long.MIN_VALUE, Long.MIN_VALUE + 1,
                -31_556_952_000_000_000L, -1001, -1, 0, 1, 1001,
                31_556_952_000_000_000L, Long.MAX_VALUE - 1, Long.MAX_VALUE};
        for (TimeUnit source : TimeUnit.values()) {
            for (long value : values) {
                FileTime time = FileTime.from(value, source);
                StringBuilder text = new StringBuilder(source + " " + value + " " + time);
                for (TimeUnit target : TimeUnit.values()) {
                    text.append(' ').append(time.to(target));
                }
                text.append(' ').append(time.toInstant());
                System.out.println(text);
            }
        }
        for (long value : values) {
            FileTime a = FileTime.fromMillis(value);
            FileTime b = FileTime.from(value, TimeUnit.MILLISECONDS);
            System.out.println("millis " + value + " " + a.equals(b) + " " + a.compareTo(b));
        }
        try {
            FileTime.from(1, null);
        } catch (Exception e) {
            System.out.println("from-null " + e.getClass().getSimpleName() + ":" + e.getMessage());
        }
        try {
            FileTime.fromMillis(1).to(null);
        } catch (Exception e) {
            System.out.println("to-null " + e.getClass().getSimpleName() + ":" + e.getMessage());
        }
    }
}
