/** The bits of a NaN that StrictMath returns. */
public class StrictMathNanBits {
    public static void main(String[] args) {
        System.out.println(Long.toHexString(Double.doubleToRawLongBits(StrictMath.log1p(-2))));
    }
}
