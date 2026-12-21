/**
 * Math's transcendental functions are within the API's error bounds but not bit-identical to
 * HotSpot's: for some of these inputs, exp and tanh differ from HotSpot by one ulp.
 */
public class MathTranscendentals {
    public static void main(String[] args) {
        for (int i = 1; i <= 60; i++) {
            double x = i * 0.37;
            System.out.println(x + " " + Long.toHexString(Double.doubleToLongBits(Math.exp(x)))
                    + " " + Long.toHexString(Double.doubleToLongBits(Math.tanh(x / 20))));
        }
    }
}
