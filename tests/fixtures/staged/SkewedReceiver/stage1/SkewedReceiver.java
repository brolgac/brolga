public class SkewedReceiver {
    static Greets pick(int n) {
        if (n > 0) {
            return new Other();
        }
        return new Greeter();
    }

    public static void main(String[] args) {
        System.out.println(pick(args.length).greet());
    }
}
