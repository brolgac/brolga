public class VersionSkew {
    public static void main(String[] args) {
        System.out.println(Calls.call());
    }
}

class Widget extends Thread {
    static int newMethod() { return 2; }
}
