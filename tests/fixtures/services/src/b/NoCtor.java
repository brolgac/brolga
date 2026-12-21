package b;

public class NoCtor implements svc.Greeter {
    public NoCtor(int x) {
    }

    public String greet() {
        return "NoCtor";
    }
}
