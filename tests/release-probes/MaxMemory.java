public class MaxMemory {
    public static void main(String[] args) {
        long max = Runtime.getRuntime().maxMemory();
        System.out.println("maxMemory " + max + ", (int) (maxMemory / 8) = " + (int) (max / 8));
    }
}
