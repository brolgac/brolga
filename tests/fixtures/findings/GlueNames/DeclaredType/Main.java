public class Main {
    static int take(brolga.internal.WaitQueue queue) {
        return queue == null ? 0 : 1;
    }

    public static void main(String[] args) {
        System.out.println(args.length);
    }
}
