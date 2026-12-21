public class Greeter implements Greets {
    long value = 0x4141414141414141L;

    public String greet() {
        return "Greeter " + value;
    }

    public String greetTo(String who) {
        return "Greeter greets " + who;
    }
}
