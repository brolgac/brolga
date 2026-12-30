public class SlotWebUnusual {
    interface Getter { int read(); }
    static final class Good implements Getter {
        public int read() { return 23; }
    }
    static int read(Object value) {
        int result;
        {
            Object old = new StringBuilder("old");
            result = old.toString().length();
        }
        Getter next = (Getter) value;
        return result + next.read();
    }
    public static void main(String[] args) {
        for (Object value : new Object[] {new Good(), new Object()}) {
            try {
                System.out.println(read(value));
            } catch (Throwable e) {
                System.out.println(e.getClass().getName());
            }
        }
    }
}
