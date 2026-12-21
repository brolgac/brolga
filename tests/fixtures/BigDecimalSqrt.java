import java.math.*;
import java.util.Random;

/** BigDecimal.sqrt over exact squares with extra trailing zeros, and non-squares, under every rounding mode. */
public class BigDecimalSqrt {
    public static void main(String[] args) {
        Random r = new Random(5);
        RoundingMode[] modes = RoundingMode.values();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            BigDecimal root = new BigDecimal(BigInteger.valueOf(r.nextInt(1_000_000)), r.nextInt(21) - 10);
            BigDecimal x = i % 2 == 0 ? root.multiply(root) : root.multiply(root).add(new BigDecimal(BigInteger.ONE, r.nextInt(30)));
            x = x.setScale(x.scale() + r.nextInt(8));
            MathContext mc = new MathContext(r.nextInt(25), modes[r.nextInt(modes.length)]);
            String result;
            try {
                BigDecimal s = x.sqrt(mc);
                result = s + " scale " + s.scale();
            } catch (ArithmeticException e) {
                result = "ArithmeticException " + e.getMessage();
            }
            out.append(x).append(' ').append(mc).append(" -> ").append(result).append('\n');
        }
        System.out.print(out);
    }
}
