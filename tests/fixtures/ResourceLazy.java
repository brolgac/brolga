import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * A loader's own enumeration is taken one element at a time, by {@code getResources} and by
 * {@code resources}: one that prints, one that throws in the middle and one that never ends. How
 * often {@code hasMoreElements} is asked is left open, so it prints nothing.
 */
public class ResourceLazy {
    static class Lazy extends ClassLoader {
        final int limit;
        final int bad;

        Lazy(int limit, int bad) {
            this.limit = limit;
            this.bad = bad;
        }

        @Override
        protected Enumeration<URL> findResources(String name) {
            System.out.println("  find " + name);
            return new Enumeration<URL>() {
                private int taken;

                @Override
                public boolean hasMoreElements() {
                    return taken < limit;
                }

                @Override
                public URL nextElement() {
                    System.out.println("  next " + ++taken);
                    if (taken == bad) {
                        throw new IllegalStateException("bad " + taken);
                    }
                    return ResourceLazy.class.getResource("/logo.png");
                }
            };
        }
    }

    /** A loader that replaces {@code getResources} itself. */
    static class Replaced extends ClassLoader {
        final Lazy own;

        Replaced(int limit) {
            own = new Lazy(limit, 0);
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            System.out.println("  getResources " + name);
            return own.findResources(name);
        }
    }

    /** A loader whose lookup fails. */
    static class Fails extends ClassLoader {
        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            throw new IOException("no " + name);
        }
    }

    static void p(String label, Callable<Object> call) {
        try {
            Object got = call.call();
            System.out.println(label + " = " + (got instanceof URL ? "address" : got));
        } catch (Exception e) {
            String cause = e.getCause() == null ? "" : " " + e.getCause().getMessage();
            System.out.println(label + " ! " + e.getClass().getSimpleName() + cause);
        }
    }

    static void walk(ClassLoader loader, String name) throws Exception {
        System.out.println("-- enumeration");
        Enumeration<URL> urls = loader.getResources(name);
        System.out.println("made");
        p("first", () -> urls.nextElement());
        p("second", () -> urls.nextElement());
        p("third", () -> urls.nextElement());
        System.out.println("-- stream");
        var stream = loader.resources(name);
        System.out.println("made");
        p("found", () -> stream.findFirst().isPresent());
    }

    public static void main(String[] args) throws Exception {
        walk(new Lazy(3, 0), "missing");
        walk(new Lazy(3, 0), "logo.png");
        walk(new Lazy(3, 2), "missing");
        walk(new Replaced(3), "missing");
        Lazy three = new Lazy(3, 0);
        p("count", () -> three.resources("missing").count());
        p("all", () -> Collections.list(three.getResources("logo.png")).size());
        p("past the end", () -> {
            var urls = new Lazy(0, 0).getResources("missing");
            return urls.nextElement();
        });
        p("count that throws", () -> new Lazy(3, 2).resources("missing").count());
        p("failing", () -> new Fails().resources("x").count());
        System.out.println("-- endless");
        Lazy endless = new Lazy(Integer.MAX_VALUE, 0);
        p("first", () -> endless.resources("missing").findFirst().get());
        p("two", () -> endless.resources("missing").limit(2).toList().size());
        p("any", () -> endless.resources("missing").anyMatch(u -> true));
        p("replaced", () -> new Replaced(Integer.MAX_VALUE).resources("m").findFirst().get());
        List<URL> taken = new java.util.ArrayList<>();
        var urls = endless.getResources("logo.png");
        taken.add(urls.nextElement());
        taken.add(urls.nextElement());
        System.out.println("taken " + taken.size());
    }
}
