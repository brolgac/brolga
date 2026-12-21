import java.util.stream.Collectors;
import money.Money;

/** Splits a bill, using the library in money.jar. */
public class Split {
    public static void main(String[] args) {
        Money bill = Money.of("100.00").plus(Money.of("15.75"));
        for (int people = 1; people <= 4; people++) {
            var shares = bill.split(people);
            String sum = shares.stream().map(Money::toString).collect(Collectors.joining(" + "));
            System.out.println(people + ": " + sum + " = " + shares.stream().reduce(new Money(0), Money::plus));
        }
    }
}
