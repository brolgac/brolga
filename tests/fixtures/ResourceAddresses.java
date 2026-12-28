import java.io.File;
import java.net.URL;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.Callable;

/** The text of resource addresses, and what differs from a jar's. */
public class ResourceAddresses {
    static void p(String label, Callable<Object> call) {
        try {
            System.out.println(label + " = " + call.call());
        } catch (Exception e) {
            System.out.println(label + " ! " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }

    static void parts(URL u) {
        System.out.println(u);
        p("  external", u::toExternalForm);
        p("  protocol", u::getProtocol);
        p("  host", () -> "[" + u.getHost() + "]");
        p("  authority", u::getAuthority);
        p("  path", u::getPath);
        p("  file", u::getFile);
        p("  uri path", () -> u.toURI().getPath());
        p("  opaque", () -> u.toURI().isOpaque());
    }

    public static void main(String[] args) throws Exception {
        Class<?> self = ResourceAddresses.class;
        ClassLoader loader = self.getClassLoader();
        URL logo = self.getResource("/logo.png");
        parts(logo);
        parts(self.getResource("/a b.png"));
        System.out.println(self.getResource("/w%#?[]{}^`|\"<>é;:@&=+$,!*'()~-_.txt"));
        System.out.println(self.getResource("/\ud83d\ude00.txt"));
        for (URL u : Collections.list(loader.getResources("META-INF/x"))) {
            parts(u);
        }
        System.out.println(loader.resources("META-INF/only2").toList());
        var later = Collections.list(loader.getResources("META-INF/x")).get(1);
        System.out.println(new URL(later, "only2"));
        System.out.println(new URL(later, "../logo.png"));
        System.out.println(new URL(logo, "other.png"));
        p("path of", () -> Path.of(logo.toURI()));
        p("file", () -> new File(logo.toURI()));
        p("last modified", () -> logo.openConnection().getLastModified());
        p("content length field", () -> logo.openConnection().getHeaderField("content-length"));
        p("folder", () -> self.getResource("/dir"));
        p("folder slash", () -> loader.getResource("dir/"));
        p("root", () -> self.getResource("/"));
        p("empty name", () -> loader.getResource(""));
        p("class file", () -> self.getResource("ResourceAddresses.class"));
        p("JDK class file", () -> loader.getResource("java/lang/Object.class"));
        p("missing", () -> new URL("resource:/nope").openStream());
        p("no entry name", () -> new URL("resource:/").openStream());
        p("no slash", () -> new URL("resource:logo.png").openStream());
        p("no such entry", () -> new URL("resource://9/logo.png").openStream());
        // A plain address belongs to no entry, so a name beside it is the first of its name.
        p("beside a plain address", () -> new String(new URL(
                loader.getResource("META-INF/x"), "only2").openStream().readAllBytes()));
        p("colon", () -> loader.getResource("c:z"));
        p("type", () -> logo.openConnection().getContentType());
        p("content", () -> logo.getContent());
        // The connection's settings are URLConnection's own, as its documentation says. The JVM's
        // connection to a jar entry takes most of these once connected and reads no property back.
        var fresh = logo.openConnection();
        fresh.setRequestProperty("a", "b");
        fresh.addRequestProperty("a", "c");
        p("property", () -> fresh.getRequestProperty("a"));
        p("properties", () -> fresh.getRequestProperties());
        fresh.connect();
        p("late use caches", () -> {
            fresh.setUseCaches(false);
            return "taken";
        });
        p("late interaction", () -> {
            fresh.setAllowUserInteraction(true);
            return "taken";
        });
        p("late modified since", () -> {
            fresh.setIfModifiedSince(5);
            return "taken";
        });
        p("late set property", () -> {
            fresh.setRequestProperty("a", "b");
            return "taken";
        });
        p("late add property", () -> {
            fresh.addRequestProperty("a", "b");
            return "taken";
        });
        p("late property", () -> fresh.getRequestProperty("a"));
        p("late properties", () -> fresh.getRequestProperties());
        p("proxy", () -> logo.openConnection(java.net.Proxy.NO_PROXY));
    }
}
