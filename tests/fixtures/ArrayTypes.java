// Every array type has its own runtime class: getClass, getName, getSimpleName, instanceof,
// checkcast and Class.isInstance see the element type, including arrays of arrays, arrays of
// interfaces, and the Cloneable and Serializable interfaces every array implements.
import java.io.Serializable;

public class ArrayTypes {
    interface Animal {}

    interface Pet extends Animal {}

    static class Dog implements Pet {}

    static class Puppy extends Dog {}

    static void tests(String label, Object o) {
        System.out.println(label
            + " Object[]=" + (o instanceof Object[])
            + " String[]=" + (o instanceof String[])
            + " CharSequence[]=" + (o instanceof CharSequence[])
            + " Comparable[]=" + (o instanceof Comparable[])
            + " Object[][]=" + (o instanceof Object[][])
            + " int[]=" + (o instanceof int[])
            + " int[][]=" + (o instanceof int[][])
            + " long[]=" + (o instanceof long[])
            + " Animal[]=" + (o instanceof Animal[])
            + " Pet[]=" + (o instanceof Pet[])
            + " Dog[]=" + (o instanceof Dog[])
            + " Puppy[]=" + (o instanceof Puppy[])
            + " Pet[][]=" + (o instanceof Pet[][])
            + " Cloneable=" + (o instanceof Cloneable)
            + " Serializable=" + (o instanceof Serializable)
            + " Runnable=" + (o instanceof Runnable)
            + " String=" + (o instanceof String));
    }

    static void names(Object o) {
        Class<?> c = o.getClass();
        System.out.println(c.getName() + " | " + c.getSimpleName() + " | " + c);
    }

    static String cast(Object o) {
        StringBuilder sb = new StringBuilder();
        try {
            Object[] a = (Object[]) o;
            sb.append("Object[]:").append(a.length);
        } catch (ClassCastException e) {
            sb.append("Object[]:CCE");
        }
        try {
            Pet[] a = (Pet[]) o;
            sb.append(" Pet[]:").append(a.length);
        } catch (ClassCastException e) {
            sb.append(" Pet[]:CCE");
        }
        try {
            Dog[][] a = (Dog[][]) o;
            sb.append(" Dog[][]:").append(a.length);
        } catch (ClassCastException e) {
            sb.append(" Dog[][]:CCE");
        }
        try {
            int[] a = (int[]) o;
            sb.append(" int[]:").append(a.length);
        } catch (ClassCastException e) {
            sb.append(" int[]:CCE");
        }
        try {
            Cloneable a = (Cloneable) o;
            sb.append(" Cloneable:").append(a != null);
        } catch (ClassCastException e) {
            sb.append(" Cloneable:CCE");
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        Object[] samples = {
            new Object[1], new String[2], new Object[3][], new String[1][1], new int[4],
            new int[2][3], new long[1], new Animal[1], new Pet[2], new Dog[3], new Puppy[1],
            new Pet[1][1], new Puppy[1][2], new Comparable[1], new CharSequence[0],
            new Serializable[0], new Cloneable[1][], new boolean[0], new char[0], new byte[0],
            new short[0], new float[0], new double[0], args, "text", new Dog(),
        };
        for (Object o : samples) {
            names(o);
            tests(o.getClass().getName(), o);
            System.out.println("  casts " + cast(o));
        }

        System.out.println("isInstance "
            + Object[].class.isInstance(new String[0]) + " "
            + String[].class.isInstance(new Object[0]) + " "
            + Pet[].class.isInstance(new Dog[0]) + " "
            + Animal[][].class.isInstance(new Pet[0][]) + " "
            + int[].class.isInstance(new long[0]) + " "
            + Object.class.isInstance(new int[0][]));
        System.out.println("class literals " + String[][].class.getName() + " " + Pet[].class.getSimpleName()
            + " " + (new String[0].getClass() == String[].class)
            + " " + ((Object) new String[0].getClass() == Object[].class)
            + " " + (new int[0][].getClass() == int[][].class));

        Object[][] multi = new Puppy[2][3];
        System.out.println("multi " + multi.getClass().getName() + " " + multi[0].getClass().getName()
            + " " + (multi[1] instanceof Dog[]) + " " + (multi[1] instanceof Pet[][]));
        long[][][] cube = new long[2][2][];
        System.out.println("cube " + cube.getClass().getName() + " " + cube[1].getClass().getSimpleName()
            + " " + (cube[1][1] == null));

        Object nullArray = null;
        System.out.println("null " + (nullArray instanceof Object[]) + " " + (String[]) nullArray);
        System.out.println("args " + args.getClass().getName() + " " + args.length);

        comparableStrings();
    }

    // A String in a Comparable[] dispatches compareTo through String's Comparable itable entry.
    @SuppressWarnings({"rawtypes", "unchecked"})
    static void comparableStrings() {
        Comparable[] words = {"pear", "apple", "pea", "", "pear", "\uD800", "\uFFFF"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < words.length; i++) {
            sb.append(words[i].compareTo(words[i + 1])).append(' ');
        }
        System.out.println("compareTo " + sb + (words instanceof String[]) + " " + ("s" instanceof Comparable));
        Object[] bad = {1, null};
        for (Object other : bad) {
            try {
                words[0].compareTo(other);
            } catch (RuntimeException e) {
                System.out.println("compareTo " + other + " " + e.getClass().getName());
            }
        }
    }
}
