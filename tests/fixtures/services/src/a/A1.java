package a;

public class A1 implements svc.Greeter {
    public A1() {
        System.out.println("new A1");
    }

    public String greet() {
        return "A1";
    }
}
