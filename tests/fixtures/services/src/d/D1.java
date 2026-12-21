package d;

public class D1 implements svc.Greeter {
    public D1() {
        System.out.println("new D1");
    }

    public String greet() {
        return "D1 " + app.Services.origin;
    }
}
