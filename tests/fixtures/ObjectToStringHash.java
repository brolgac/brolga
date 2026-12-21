// Object.toString prints the hash that hashCode() returns, so an override changes it, a throwing
// override propagates, and one that allocates or counts runs once per call.
public class ObjectToStringHash {
    static class Constant {
        public int hashCode() {
            return 42;
        }
    }

    static class Negative {
        public int hashCode() {
            return -1;
        }
    }

    static class Throws {
        public int hashCode() {
            throw new IllegalStateException("no hash");
        }
    }

    static class Counting {
        int calls;

        public int hashCode() {
            calls++;
            byte[] garbage = new byte[1 << 10];
            return garbage.length + calls;
        }
    }

    static class Inherited extends Constant {}

    public static void main(String[] args) {
        System.out.println(new Constant());
        System.out.println(new Negative());
        System.out.println(new Inherited());
        System.out.println("" + new Constant() + "|" + String.valueOf(new Negative()));
        try {
            System.out.println(new Throws());
        } catch (IllegalStateException e) {
            System.out.println("caught " + e.getMessage());
        }
        Counting counting = new Counting();
        String first = counting.toString();
        String second = counting.toString();
        System.out.println(first + " " + second + " " + counting.calls);
        Object plain = new Object();
        System.out.println(plain.toString().equals("java.lang.Object@" + Integer.toHexString(plain.hashCode())));
        int[] array = new int[3];
        System.out.println(array.toString().equals("[I@" + Integer.toHexString(array.hashCode())));
        System.out.println(new Object[0].toString().startsWith("[Ljava.lang.Object;@"));
    }
}
