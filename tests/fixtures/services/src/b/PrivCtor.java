package b;

public class PrivCtor implements svc.Greeter {
    private PrivCtor() {
    }

    public String greet() {
        return "PrivCtor";
    }
}
