public class D9 implements I9 {
    public int m() {
        return 2;
    }

    public static void main(String[] args) {
        new C9();
        I9 i = new D9();
        System.out.println(i.m());
    }
}
