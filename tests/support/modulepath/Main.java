package app;

import java.util.ServiceLoader;

public class Main {
    public static void main(String[] args) {
        // BEGIN replacement: ModulePath
        for (Greeter g : ServiceLoader.load(Greeter.class)) System.out.println(g);
        // END replacement: ModulePath
        System.out.println("done");
    }
}
