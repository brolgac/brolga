// Its call names D10.finalize, which resolves to Object.finalize on the JDK once C10 loses its own.
public class D10 extends C10 {
    public static void main(String[] args) throws Throwable {
        new D10().finalize();
        System.out.println(1);
    }
}
