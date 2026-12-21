// A toString() that throws while a concatenation or a record's toString is being built leaves
// no half-built text behind, however many times the exception is caught.
public class ConcatThrowingToString {
    record Holder(String pad, Object child) {}

    static class Bad {
        static int count;

        public String toString() {
            throw new IllegalStateException("bad " + ++count);
        }
    }

    static class Fine {
        public String toString() {
            return "fine";
        }
    }

    public static void main(String[] args) {
        String pad = "p".repeat(1 << 13);
        int caught = 0;
        for (int i = 0; i < 2000; i++) {
            try {
                String text = new Holder(pad, new Bad()).toString();
                System.out.println(text.length());
            } catch (IllegalStateException e) {
                caught++;
            }
            try {
                String text = pad + new Bad() + "tail";
                System.out.println(text.length());
            } catch (IllegalStateException e) {
                caught++;
            }
        }
        System.out.println(caught + " " + Bad.count);
        System.out.println(new Holder("ok", new Fine()));
        System.out.println(new Holder("ok", null));
        System.out.println(new Holder(null, new Holder("in", 1.5)));
        System.out.println("a" + new Fine() + null + 1 + 'c' + 2.5 + true);
        Object absent = new Object() {
            public String toString() {
                return null;
            }
        };
        System.out.println("x" + absent + "y");
    }
}
