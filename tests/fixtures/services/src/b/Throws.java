package b;

public class Throws implements svc.Greeter {
    public Throws() {
        throw new IllegalStateException("boom");
    }

    public String greet() {
        return "Throws";
    }
}
