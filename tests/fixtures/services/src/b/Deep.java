package b;

/** Its constructor throws an Error, which is wrapped like any other throwable. */
public class Deep implements svc.Greeter {
    public Deep() {
        throw new StackOverflowError("deep");
    }

    public String greet() {
        return "Deep";
    }
}
