package app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Class path resources found with Class and ClassLoader lookups, as `java -cp` finds them. */
public class ResourceLookup {
    static String read(InputStream in) throws IOException {
        if (in == null) {
            return "null";
        }
        try (in) {
            return "[" + new String(in.readAllBytes(), StandardCharsets.UTF_8).trim() + "]";
        }
    }

    static class Nested {
        static InputStream open() {
            return Nested.class.getResourceAsStream("greeting.txt");
        }
    }

    public static void main(String[] args) throws IOException {
        Class<ResourceLookup> self = ResourceLookup.class;
        System.out.println("relative " + read(self.getResourceAsStream("greeting.txt")));
        System.out.println("absolute " + read(self.getResourceAsStream("/shared/data.txt")));
        System.out.println("missing " + read(self.getResourceAsStream("absent.txt")));
        System.out.println("nested " + read(Nested.open()));
        System.out.println("from jar " + read(self.getResourceAsStream("/lib/packed.txt")));
        ClassLoader loader = self.getClassLoader();
        System.out.println("loader is system " + (loader == ClassLoader.getSystemClassLoader()));
        System.out.println("String loader " + String.class.getClassLoader());
        System.out.println("loader name " + read(loader.getResourceAsStream("shared/data.txt")));
        System.out.println("loader slash " + read(loader.getResourceAsStream("/shared/data.txt")));
        System.out.println("system " + read(ClassLoader.getSystemResourceAsStream("app/greeting.txt")));
        System.out.println("bootstrap class " + read(String.class.getResourceAsStream("/shared/data.txt")));
        String built = "shared/" + (args.length == 0 ? "computed" : "x") + ".txt";
        System.out.println("built name " + (loader.getResourceAsStream(built) == null ? "not embedded" : "embedded"));
    }
}
