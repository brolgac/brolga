// An array implements Cloneable and Serializable without being a class with methods of its own.

import java.io.Serializable;

public class InterfaceReceiverArrays {
    static String cloneable(Cloneable value) {
        return value.toString();
    }

    static int serializable(Serializable value) {
        return value.hashCode();
    }

    public static void main(String[] args) {
        int[] array = {1, 2, 3};
        System.out.println(cloneable(array).startsWith("[I@"));
        System.out.println(serializable(array) == array.hashCode());
        try {
            cloneable(null);
        } catch (NullPointerException expected) {
            System.out.println("null");
        }
    }
}
