// ValueRange's messages for checkValidValue and checkValidIntValue. classlib's ValueRange
// follows this output on OpenJDK 25.
//
// Run: java tests/probes/ValueRangeMessages.java
import java.time.temporal.*;
public class ValueRangeMessages {
    static void t(String l, Runnable r) { try { r.run(); System.out.println(l + " ok"); } catch (RuntimeException e) { System.out.println(l + " ! " + e.getMessage()); } }
    public static void main(String[] a) {
        t("hour 24", () -> ChronoField.HOUR_OF_DAY.range().checkValidIntValue(24, ChronoField.HOUR_OF_DAY));
        t("epochday 5", () -> ChronoField.EPOCH_DAY.range().checkValidIntValue(5, ChronoField.EPOCH_DAY));
        t("null field", () -> ValueRange.of(1, 10).checkValidIntValue(11, null));
        t("null field value", () -> ValueRange.of(1, 10).checkValidValue(11, null));
        t("smallest max", () -> ValueRange.of(1, 1, 28, 31).checkValidIntValue(32, ChronoField.DAY_OF_MONTH));
    }
}
