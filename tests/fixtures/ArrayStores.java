// aastore checks the element type of the array object, not the static type of the array
// variable, and throws ArrayStoreException naming the stored value's class. Stores that the
// compiler proves safe are mixed in, so eliding their check cannot change behavior.
public class ArrayStores {
    interface Shape {}

    interface Round extends Shape {}

    static class Circle implements Round {}

    static final class Square implements Shape {}

    static class Base {}

    static class Derived extends Base {}

    static void store(String label, Object[] array, Object value) {
        try {
            array[0] = value;
            System.out.println(label + " ok " + (array[0] == value));
        } catch (ArrayStoreException e) {
            System.out.println(label + " " + e + " kept " + array[0]);
        }
    }

    static void storeAt(Object[] array, int index, Object value) {
        try {
            array[index] = value;
            System.out.println("storeAt ok");
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("storeAt bounds " + e.getMessage());
        } catch (ArrayStoreException e) {
            System.out.println("storeAt store " + e.getMessage());
        } catch (NullPointerException e) {
            System.out.println("storeAt null");
        }
    }

    static void covariance() {
        store("string into String[]", new String[1], "s");
        store("integer into String[]", new String[1], 1);
        store("int[] into Integer[]", new Integer[1], new int[0]);
        store("string into Runnable[]", new Runnable[1], "s");
        store("lambda into Runnable[]", new Runnable[1], (Runnable) () -> {});
        store("String[][] into Object[][]", new Object[1][], new String[0][]);
        store("Object[] into String[][]", new String[1][], new Object[0]);
        store("String[] into Comparable[][]", new Comparable[1][], new String[0]);
        store("double into Number[]", new Number[1], 2.0);
        store("null into String[]", new String[1], null);
        store("Circle into Shape[]", new Shape[1], new Circle());
        store("Circle into Round[]", new Round[1], new Circle());
        store("Square into Round[]", new Round[1], new Square());
        store("Round[] into Shape[][]", new Shape[1][], new Round[0]);
        store("Shape[] into Round[][]", new Round[1][], new Shape[0]);
        store("Derived into Base[]", new Base[1], new Derived());
        store("Base into Derived[]", new Derived[1], new Base());
        store("int[][] into Object[]", new Object[1], new int[0][]);
        store("long[] into int[][]", new int[1][], new long[0]);
        store("Cloneable into Cloneable[]", new Cloneable[1], new int[0]);
        store("Serializable into Serializable[]", new java.io.Serializable[1], "s");
        store("Object into Object[]", new Object[1], new Object());

        // The array check comes after the null check and the bounds check.
        storeAt(null, 0, 1);
        storeAt(new String[1], 3, 1);
        storeAt(new String[1], 0, 1);
    }

    static Object[] pick(int which) {
        return which == 0 ? new Object[2] : new String[2];
    }

    // The checks javac and the optimizer see differently: a fresh array, a final element
    // class, a value of a known class, and an array whose class is decided at run time.
    static void provenOrNot() {
        String[] fresh = new String[3];
        fresh[0] = "a";
        fresh[1] = null;
        fresh[2] = String.valueOf(7);
        System.out.println(fresh[0] + "," + fresh[1] + "," + fresh[2]);

        Object[] objects = new Object[2];
        objects[0] = fresh;
        objects[1] = 5;
        System.out.println(objects.length + " " + objects[1]);

        Derived[] derived = new Derived[1];
        derived[0] = new Derived();
        Base[] bases = derived;
        try {
            bases[0] = new Base();
            System.out.println("base stored");
        } catch (ArrayStoreException e) {
            System.out.println("through alias " + e.getMessage());
        }

        for (int which = 0; which < 2; which++) {
            Object[] array = pick(which);
            try {
                array[1] = which;
                System.out.println("pick " + which + " stored");
            } catch (ArrayStoreException e) {
                System.out.println("pick " + which + " " + e.getMessage());
            }
        }

        Square[] squares = new Square[2];
        fill(squares, new Square());
        System.out.println("squares " + (squares[0] == squares[1]));

        String[][] grid = new String[2][2];
        Object[][] objectGrid = grid;
        try {
            objectGrid[0] = new Integer[0];
        } catch (ArrayStoreException e) {
            System.out.println("grid row " + e.getMessage());
        }
        objectGrid[1] = new String[] {"x"};
        System.out.println("grid " + grid[1][0]);
    }

    static void fill(Square[] array, Square value) {
        for (int i = 0; i < array.length; i++) {
            array[i] = value;
        }
    }

    static void literals() {
        Object[] mixed = {1, "two", 3.0, null};
        System.out.println("mixed " + mixed.length + " " + mixed.getClass().getName());
        Number[] numbers = {1, 2L, 3.0f};
        Object[] asObjects = numbers;
        try {
            asObjects[0] = "not a number";
        } catch (ArrayStoreException e) {
            System.out.println("literal " + e.getMessage());
        }
        Object[][] nested = {{1}, new String[] {"s"}};
        try {
            nested[1][0] = 2;
        } catch (ArrayStoreException e) {
            System.out.println("nested literal " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        covariance();
        provenOrNot();
        literals();
    }
}
