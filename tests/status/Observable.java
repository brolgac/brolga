/** Not planned: java.util.Observable and Observer are deprecated. */
public class Observable {
    public static void main(String[] args) {
        java.util.Observable source = new java.util.Observable();
        System.out.println(source.countObservers());
    }
}
