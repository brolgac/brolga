package a;

public class A2 implements svc.Greeter {
    public A2() {
        System.out.println("new A2");
    }

    public String greet() {
        return "A2";
    }
}
