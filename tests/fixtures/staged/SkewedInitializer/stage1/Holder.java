public class Holder {
    static Greets first;
    static final Greets[] ALL;

    static {
        first = new Greeter();
        ALL = new Greets[] {first};
    }
}
