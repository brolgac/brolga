public class SkewedSameShape {
    static Named pick(int n) {
        if (n > 0) {
            return new Kept();
        }
        return new Dropped();
    }

    public static void main(String[] args) {
        System.out.println(pick(args.length).name());
    }
}
