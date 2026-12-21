package app;

public class Main {
    public static void main(String[] args) {
        System.out.println("providers " + java.util.ServiceLoader.load(Greeter.class).stream().count());
    }
}
