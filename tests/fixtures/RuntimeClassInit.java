// Initializes every class the runtime creates objects of without a `new`, so a test can check
// how class initialization planning classifies each one.

public class RuntimeClassInit {
    public static void main(String[] args) {
        Object[] made = {
            new String("s"),
            new StringIndexOutOfBoundsException(),
            new NumberFormatException(),
            new OutOfMemoryError(),
            new StackOverflowError(),
            new NullPointerException(),
            new ArrayIndexOutOfBoundsException(),
            new ClassCastException(),
            new ArithmeticException(),
            new NegativeArraySizeException(),
            new IllegalArgumentException(),
            new IllegalStateException(),
            new ArrayStoreException(),
            new CloneNotSupportedException(),
            new IncompatibleClassChangeError(),
            new IllegalAccessError(),
        };
        System.out.println(made.length);
    }
}
