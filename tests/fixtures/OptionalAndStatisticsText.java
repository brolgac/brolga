import java.util.*;

/** toString of OptionalInt, OptionalLong, OptionalDouble and the summary statistics classes. */
public class OptionalAndStatisticsText {
    public static void main(String[] a) {
        System.out.println(OptionalInt.of(9) + " " + OptionalInt.empty());
        System.out.println(OptionalLong.of(9) + " " + OptionalLong.empty());
        System.out.println(OptionalDouble.of(1.5) + " " + OptionalDouble.empty() + " " + OptionalDouble.of(1e20));
        IntSummaryStatistics i = new IntSummaryStatistics();
        System.out.println(i);
        i.accept(1); i.accept(-4);
        System.out.println(i);
        LongSummaryStatistics l = new LongSummaryStatistics();
        System.out.println(l);
        l.accept(1); l.accept(10_000_000_000L);
        System.out.println(l);
        DoubleSummaryStatistics d = new DoubleSummaryStatistics();
        System.out.println(d);
        d.accept(0.5); d.accept(1e10);
        System.out.println(d);
        System.out.println(new IntSummaryStatistics() { }.toString().replaceAll("\\{.*", ""));
    }
}
