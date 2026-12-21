package b;

/** A static `provider` method is used only for providers in named modules. */
public class Factory implements svc.Greeter {
    public Factory() {
        System.out.println("new Factory");
    }

    public static Factory provider() {
        System.out.println("provider()");
        return new Factory();
    }

    public String greet() {
        return "Factory";
    }
}
