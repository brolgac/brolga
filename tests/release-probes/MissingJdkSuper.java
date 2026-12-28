public class MissingJdkSuper {
    static class Task extends java.util.Observable {}
    public static void main(String[] args) { System.out.println(new Task().hashCode()); }
}
