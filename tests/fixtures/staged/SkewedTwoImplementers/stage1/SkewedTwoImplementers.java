public class SkewedTwoImplementers {
    static Shape shape(int n) {
        return switch (n) {
            case 3 -> new Triangle();
            case 4 -> new Square();
            default -> new Lost();
        };
    }

    public static void main(String[] args) {
        System.out.println(shape(3 + args.length).sides() + shape(4 + args.length).sides());
        System.out.println(shape(args.length).sides());
    }
}
