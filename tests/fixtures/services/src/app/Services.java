package app;

import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.stream.Stream;
import svc.Empty;
import svc.Greeter;
import svc.Unused;

/**
 * ServiceLoader over providers in two jars and a directory, run on `java -cp` and compiled.
 * The class path is `main:a.jar:b.jar:dir:bad`, where `bad` holds a malformed file.
 */
public class Services {
    /** A provider reads this static of the entry class, which is initialized before main. */
    public static String origin = start();

    static String start() {
        System.out.println("Services init");
        return "from Services";
    }

    /** The JVM names a malformed file by its URL; only the part from `META-INF` is compared. */
    static String message(Throwable e) {
        String text = e.getMessage();
        int file = text.indexOf("META-INF/services/");
        int start = text.indexOf(": ") + 2;
        if (file > start) {
            text = text.substring(0, start) + text.substring(file);
        }
        Throwable cause = e.getCause();
        return cause == null ? text : text + " / " + cause.getClass().getName() + ": " + cause.getMessage();
    }

    static void each(String label, Iterable<Greeter> loader) {
        System.out.println("-- " + label);
        Iterator<Greeter> it = loader.iterator();
        while (it.hasNext()) {
            try {
                System.out.println("got " + it.next().greet());
            } catch (ServiceConfigurationError e) {
                System.out.println("error " + message(e));
            }
        }
    }

    static void stream(String label, ServiceLoader<Greeter> loader) {
        System.out.println("-- " + label);
        try {
            loader.stream().forEach(p -> System.out.println("type " + p.type().getName()));
        } catch (ServiceConfigurationError e) {
            System.out.println("stream error " + message(e));
        }
    }

    /** Reloads after the n-th provider of a stream over a loader that has cached nothing. */
    static void reloadDuringStream(int n) {
        ServiceLoader<Greeter> loader = ServiceLoader.load(Greeter.class);
        int[] seen = {0};
        try {
            loader.stream().forEach(p -> {
                System.out.println("type " + p.type().getName());
                if (++seen[0] == n) {
                    loader.reload();
                }
            });
            System.out.println("completed");
        } catch (ConcurrentModificationException e) {
            System.out.println("reload during stream " + n + " " + e.getClass().getName());
        }
    }

    static void reloadBeforeConsuming(boolean cacheFirst) {
        ServiceLoader<Greeter> loader = ServiceLoader.load(Greeter.class);
        // Each failing entry ends one pass; the last pass reaches the end and completes the cache.
        for (boolean complete = false; cacheFirst && !complete; ) {
            try {
                loader.stream().forEach(p -> { });
                complete = true;
            } catch (ServiceConfigurationError e) {
                // The next pass starts after the entry that failed.
            }
        }
        Stream<ServiceLoader.Provider<Greeter>> stream = loader.stream();
        loader.reload();
        try {
            System.out.println("reload before consuming, cached " + cacheFirst + ": " + stream.count());
        } catch (ConcurrentModificationException e) {
            System.out.println("reload before consuming, cached " + cacheFirst + ": " + e.getClass().getName());
        }
    }

    public static void main(String[] args) {
        ServiceLoader<Greeter> loader = ServiceLoader.load(Greeter.class);
        System.out.println("loaded " + loader);
        each("first", loader);
        each("second", loader);
        loader.reload();
        each("after reload", loader);

        System.out.println("findFirst " + ServiceLoader.load(Greeter.class).findFirst().map(Greeter::greet));
        System.out.println("with loader "
                + ServiceLoader.load(Greeter.class, Services.class.getClassLoader()).findFirst().map(Greeter::greet));
        System.out.println("null loader " + ServiceLoader.load(Greeter.class, null).findFirst().map(Greeter::greet));
        System.out.println("empty " + ServiceLoader.load(Empty.class).findFirst());
        System.out.println("installed " + ServiceLoader.loadInstalled(Greeter.class).findFirst());
        System.out.println("unused is named only " + Unused.class.getName());

        ServiceLoader<Greeter> streamed = ServiceLoader.load(Greeter.class);
        stream("stream 1", streamed);
        stream("stream 2", streamed);
        stream("stream 3", streamed);
        each("iterator after streams", streamed);
        stream("stream after iterator", streamed);

        System.out.println("-- providers");
        ServiceLoader<Greeter> providers = ServiceLoader.load(Greeter.class);
        ServiceLoader.Provider<Greeter> first = providers.stream().findFirst().get();
        System.out.println("new instance each get " + (first.get() != first.get()));
        try {
            providers.stream().filter(p -> p.type().getName().equals("b.Abs")).findFirst().get().get();
        } catch (ServiceConfigurationError e) {
            System.out.println("abstract get " + message(e));
        }

        System.out.println("-- iterator edges");
        ServiceLoader<Greeter> edges = ServiceLoader.load(Greeter.class);
        Iterator<Greeter> it = edges.iterator();
        System.out.println("hasNext twice " + it.hasNext() + " " + it.hasNext());
        it.next();
        edges.reload();
        try {
            it.hasNext();
        } catch (ConcurrentModificationException e) {
            System.out.println("after reload " + e.getClass().getName());
        }
        reloadDuringStream(1);
        reloadDuringStream(2);
        reloadBeforeConsuming(false);
        reloadBeforeConsuming(true);
        Iterator<Greeter> drain = ServiceLoader.load(Greeter.class).iterator();
        int steps = 0;
        while (steps++ < 100) {
            try {
                drain.next();
            } catch (ServiceConfigurationError e) {
                // Counted out; the iterator moves past a failing entry.
            } catch (NoSuchElementException e) {
                System.out.println("exhausted after " + steps + " steps");
                break;
            }
        }
        try {
            drain.remove();
        } catch (UnsupportedOperationException e) {
            System.out.println("remove " + e.getClass().getName());
        }
    }
}
