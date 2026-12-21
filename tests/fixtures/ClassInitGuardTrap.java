public class ClassInitGuardTrap {
    static class Late {
        static int value;

        static {
            value = 7;
            System.out.println("Late initialized");
        }
    }

    public static void main(String[] args) {
        System.out.println(Late.value);
    }
}
