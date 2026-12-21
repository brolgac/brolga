// Classes whose superclass the JDK has and this class library does not, beside one whose
// superclass it does have.
import java.util.AbstractList;

public class MissingJdkSuperclass {
    static class Window extends java.awt.Frame {}

    static class Panel extends javax.swing.JPanel {}

    static class Numbers extends AbstractList<Integer> {
        @Override
        public Integer get(int index) {
            return index;
        }

        @Override
        public int size() {
            return 3;
        }
    }

    public static void main(String[] args) {
        Object[] all = {new Numbers(), new Window()};
        for (Object o : all) {
            System.out.println(o.hashCode() != 0);
        }
    }
}
