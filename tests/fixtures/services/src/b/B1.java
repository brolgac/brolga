package b;

public class B1 implements svc.Greeter {
    public B1() {
        System.out.println("new B1");
    }

    public String greet() {
        return "B1";
    }
}
