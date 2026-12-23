/** Doubles whose bits all lie in the low 16, which code for a newer aarch64 CPU loads differently. */
public class SmallestDoubles {
    static double[] kept = new double[3];

    public static void main(String[] args) {
        kept[args.length] = Double.MIN_VALUE;
        kept[args.length + 1] = 3 * Double.MIN_VALUE;
        kept[args.length + 2] = -Double.MIN_VALUE;
        for (double d : kept) {
            System.out.println(d + " " + Double.doubleToRawLongBits(d));
        }
    }
}
