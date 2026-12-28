import java.io.File;
import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Lookups of resource addresses and what the addresses give, where a jar and a compiled program
 * agree. {@code ResourceUrls} in {@code classpath.rs} writes the resources and runs both on jars.
 * The escaped text after the jar's {@code !/} is the text after {@code resource:/}.
 */
public class ResourceUrls {
    static void p(String label, Callable<Object> call) {
        try {
            Object got = call.call();
            System.out.println(label + " = " + (got instanceof URL url ? name(url) : got));
        } catch (Exception e) {
            System.out.println(label + " ! " + e.getClass().getSimpleName());
        }
    }

    /** The address without what says where the resource is. */
    static String name(URL url) {
        String text = url.toString();
        int bang = text.indexOf("!/");
        if (bang >= 0) {
            return text.substring(bang + 2);
        }
        return text.substring(text.indexOf('/', text.startsWith("resource://") ? 11 : 9) + 1);
    }

    static String read(URL url) throws IOException {
        if (url == null) {
            return "null";
        }
        try (var in = url.openStream()) {
            return "[" + new String(in.readAllBytes()) + "]";
        }
    }

    static List<String> all(Enumeration<URL> urls) throws IOException {
        var texts = new java.util.ArrayList<String>();
        for (URL url : Collections.list(urls)) {
            texts.add(name(url) + read(url));
        }
        return texts;
    }

    static void address(URL u) {
        System.out.println("== " + name(u));
        p("port", u::getPort);
        p("default port", u::getDefaultPort);
        p("query", u::getQuery);
        p("ref", u::getRef);
        p("user info", u::getUserInfo);
        p("read", () -> read(u));
        p("uri", () -> u.toURI().toString().equals(u.toString()));
        p("path of", () -> Path.of(u.toURI()));
        p("file", () -> new File(u.toURI()));
        p("relative", () -> read(new URL(u, "other.png")));
        p("root", () -> read(new URL(u, "/logo.png")));
        p("reparsed", () -> read(new URL(u.toString())));
        p("equal", () -> u.equals(new URL(u.toString())));
        p("same hash", () -> u.hashCode() == new URL(u.toString()).hashCode());
        p("with ref", () -> u.equals(new URL(u, "#f")) + " " + u.sameFile(new URL(u, "#f")));
        p("length", () -> u.openConnection().getContentLength());
        p("long length", () -> u.openConnection().getContentLengthLong());
        p("type", () -> u.openConnection().getContentType());
        p("encoding", () -> u.openConnection().getContentEncoding());
        p("date", () -> u.openConnection().getDate());
        p("expiration", () -> u.openConnection().getExpiration());
        p("header 0", () -> u.openConnection().getHeaderField(0));
        p("header key 0", () -> u.openConnection().getHeaderFieldKey(0));
        p("headers", () -> u.openConnection().getHeaderFields());
        p("input", () -> u.openConnection().getDoInput());
        p("caches", () -> u.openConnection().getUseCaches());
        p("new stream", () -> {
            var c = u.openConnection();
            return c.getInputStream() != c.getInputStream();
        });
        p("connection address", () -> name(u.openConnection().getURL()));
        p("output", () -> u.openConnection().getOutputStream());
        p("output set", () -> {
            var c = u.openConnection();
            c.setDoOutput(true);
            return c.getOutputStream();
        });
        p("proxy", () -> u.openConnection(Proxy.NO_PROXY));
        p("no input", () -> {
            var c = u.openConnection();
            c.setDoInput(false);
            return c.getInputStream().read();
        });
    }

    static void connected(URL u) throws IOException {
        URLConnection c = u.openConnection();
        c.connect();
        c.connect();
        p("closed then again", () -> {
            c.getInputStream().close();
            return c.getInputStream().read();
        });
        p("do input late", () -> {
            c.setDoInput(true);
            return 1;
        });
        p("do output late", () -> {
            c.setDoOutput(false);
            return 1;
        });
        p("timeouts", () -> {
            c.setConnectTimeout(5);
            c.setReadTimeout(6);
            return c.getConnectTimeout() + " " + c.getReadTimeout();
        });
    }

    static void missing(URL u) throws IOException {
        URL gone = new URL(u, "nope");
        p("missing address", () -> name(gone));
        p("missing open", () -> gone.openStream());
        p("missing connect", () -> {
            gone.openConnection().connect();
            return 1;
        });
        p("missing content", () -> gone.getContent());
        p("missing length", () -> gone.openConnection().getContentLength());
        p("missing headers", () -> gone.openConnection().getHeaderFields());
        p("missing named type", () -> new URL(u, "nope.png").openConnection().getContentType());
        p("missing type", () -> gone.openConnection().getContentType());
        p("escape", () -> new URL(u, "%6cogo.png").openStream().read());
        p("bad escape", () -> new URL(u, "%zz").openStream());
        p("query", () -> new URL(u, "logo.png?x").openStream());
    }

    /** A loader of the program's own that adds a resource. */
    static class Finds extends ClassLoader {
        final URL added;

        Finds(URL added) {
            this.added = added;
        }

        @Override
        protected URL findResource(String name) {
            System.out.println("  findResource " + name);
            return name.startsWith("extra") ? added : null;
        }

        @Override
        protected Enumeration<URL> findResources(String name) throws IOException {
            System.out.println("  findResources " + name);
            return Collections.enumeration(List.of(added));
        }
    }

    static class Replaces extends ClassLoader {
        @Override
        public URL getResource(String name) {
            System.out.println("  getResource " + name);
            return super.getResource("logo.png");
        }
    }

    static class Plain extends ClassLoader {
    }

    public static void main(String[] args) throws Exception {
        Class<?> self = ResourceUrls.class;
        ClassLoader loader = self.getClassLoader();
        System.out.println("-- class");
        p("relative", () -> self.getResource("logo.png"));
        p("absolute", () -> self.getResource("/logo.png"));
        p("missing", () -> self.getResource("/nope"));
        p("dot dot", () -> self.getResource("/a/../logo.png"));
        p("dot", () -> self.getResource("./logo.png"));
        p("empty segment", () -> self.getResource("/dir//g.txt"));
        p("array", () -> ResourceUrls[].class.getResource("logo.png"));
        p("primitive", () -> int.class.getResource("/logo.png"));
        p("primitive array", () -> int[].class.getResource("/logo.png"));
        p("JDK", () -> String.class.getResource("/logo.png"));
        p("JDK array", () -> String[].class.getResource("/logo.png"));
        p("null", () -> self.getResource(null));
        p("null primitive", () -> int.class.getResource(null));
        Class<?> unknown = args.length == 0 ? self : String.class;
        p("unknown receiver", () -> unknown.getResource("/dir/g.txt"));

        System.out.println("-- loaders");
        p("loader", () -> loader.getResource("logo.png"));
        p("loader slash", () -> loader.getResource("/logo.png"));
        p("loader missing", () -> loader.getResource("nope"));
        p("system loader", () -> ClassLoader.getSystemClassLoader().getResource("dir/g.txt"));
        p("system", () -> ClassLoader.getSystemResource("logo.png"));
        p("system missing", () -> ClassLoader.getSystemResource("nope"));
        p("resources", () -> all(loader.getResources("META-INF/x")));
        p("system resources", () -> all(ClassLoader.getSystemResources("META-INF/x")));
        p("stream", () -> loader.resources("META-INF/x").map(ResourceUrls::name).toList());
        for (String name : new String[] {"META-INF/x", "absent"}) {
            p("stream flags of " + name, () -> {
                var walk = loader.resources(name).spliterator();
                return Integer.toHexString(walk.characteristics()) + " " + walk.estimateSize()
                        + " " + walk.getExactSizeIfKnown();
            });
            p("mapped stream flags of " + name, () -> Integer.toHexString(
                    loader.resources(name).map(u -> u).spliterator().characteristics()));
        }
        p("one", () -> all(loader.getResources("logo.png")));
        p("second entry only", () -> all(loader.getResources("META-INF/only2")));
        p("none", () -> all(loader.getResources("nope")));
        p("none slash", () -> all(loader.getResources("/logo.png")));
        p("first is getResource", () -> loader.getResources("META-INF/x").nextElement()
                .equals(loader.getResource("META-INF/x")));
        p("past the end", () -> {
            var e = loader.getResources("nope");
            return e.nextElement();
        });
        p("null", () -> loader.getResource(null));
        p("null system", () -> ClassLoader.getSystemResource(null));
        p("null resources", () -> loader.getResources(null));
        p("null system resources", () -> ClassLoader.getSystemResources(null));
        p("null stream", () -> loader.resources(null));

        System.out.println("-- relative in each entry");
        for (URL u : Collections.list(loader.getResources("META-INF/x"))) {
            p("own", () -> read(u));
            p("sibling", () -> read(new URL(u, "both")));
        }
        var later = Collections.list(loader.getResources("META-INF/x")).get(1);
        p("only in the later entry", () -> read(new URL(later, "only2")));
        p("not in the later entry", () -> read(new URL(later, "only1")));
        p("later reparsed", () -> read(new URL(later.toString())));
        p("later root", () -> read(new URL(later, "/META-INF/only2")));
        p("later equals first", () -> later.equals(loader.getResource("META-INF/x")));
        loader.getResources("META-INF/both");
        loader.getResource("META-INF/only1");

        System.out.println("-- own loaders");
        URL logo = loader.getResource("logo.png");
        ClassLoader finds = new Finds(self.getResource("/dir/g.txt"));
        p("parent first", () -> finds.getResource("logo.png"));
        p("found", () -> finds.getResource("extra/a"));
        p("not found", () -> finds.getResource("nope"));
        p("parent then own", () -> all(finds.getResources("logo.png")));
        p("own alone", () -> all(finds.getResources("nope")));
        p("own stream", () -> finds.resources("logo.png").map(ResourceUrls::name).toList());
        ClassLoader replaces = new Replaces();
        p("replaced", () -> replaces.getResource("anything"));
        ClassLoader plain = new Plain();
        p("plain", () -> plain.getResource("logo.png"));
        p("plain missing", () -> plain.getResource("nope"));
        p("plain resources", () -> all(plain.getResources("META-INF/x")));

        String[] names = {"/logo.png", "/a b.png", "/w%#?[]{}^`|\"<>é;:@&=+$,!*'()~-_.txt",
            "/empty.txt", "/noext", "/page.txt", "/bytes"};
        self.getResource("/logo.png");
        self.getResource("/a b.png");
        self.getResource("/w%#?[]{}^`|\"<>é;:@&=+$,!*'()~-_.txt");
        self.getResource("/empty.txt");
        self.getResource("/noext");
        self.getResource("/page.txt");
        self.getResource("/bytes");
        self.getResource("/other.png");
        for (String n : names) {
            address(self.getResource(n));
        }
        System.out.println("-- connected");
        connected(logo);
        System.out.println("-- missing");
        missing(logo);
    }
}
