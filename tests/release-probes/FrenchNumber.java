import java.util.Locale;

public class FrenchNumber {
    public static void main(String[] args) {
        System.out.println(String.format(Locale.FRANCE, "%,.2f", 1234.5));
    }
}
