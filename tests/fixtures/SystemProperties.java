import java.util.Map;
import java.util.Properties;

/**
 * System properties and the environment. Values that describe the machine must equal the JVM's
 * on the same machine. Values that describe the runtime itself are compared as relations.
 */
public class SystemProperties {
    private static final String[] MACHINE_FACTS = {
        "user.dir", "user.home", "user.name", "os.name", "os.arch", "os.version",
        "file.separator", "path.separator", "line.separator", "java.version",
        "java.specification.version", "java.specification.name", "java.specification.vendor",
        "java.vm.specification.version", "java.vm.specification.name",
        "java.vm.specification.vendor", "java.class.version", "java.io.tmpdir", "file.encoding",
        "native.encoding", "stdout.encoding", "stderr.encoding", "stdin.encoding",
    };

    public static void main(String[] args) {
        for (String key : MACHINE_FACTS) {
            System.out.println(key + "=" + escape(System.getProperty(key)));
        }
        Properties all = System.getProperties();
        for (String key : MACHINE_FACTS) {
            if (!System.getProperty(key).equals(all.getProperty(key))) {
                System.out.println("getProperties disagrees on " + key);
            }
        }
        System.out.println("same Properties object: " + (all == System.getProperties()));

        // These describe the runtime, so only their presence and shape are compared.
        String vm = System.getProperty("java.vm.name");
        System.out.println("java.vm.name present: " + (vm != null && !vm.isEmpty()));
        System.out.println("java.vm.version present: " + (System.getProperty("java.vm.version") != null));
        System.out.println("java.vendor present: " + (System.getProperty("java.vendor") != null));
        System.out.println("java.class.path is a string: " + (System.getProperty("java.class.path") != null));
        System.out.println("version starts with spec version: "
                + System.getProperty("java.version").startsWith(System.getProperty("java.specification.version")));
        System.out.println("line.separator matches: " + System.lineSeparator().equals(System.getProperty("line.separator")));

        System.out.println(System.getProperty("no.such.property"));
        System.out.println(System.getProperty("no.such.property", "fallback"));
        System.out.println(System.getProperty("os.name", "fallback").equals(System.getProperty("os.name")));
        System.out.println(System.setProperty("fixture.key", "one"));
        System.out.println(System.setProperty("fixture.key", "two"));
        System.out.println(System.getProperty("fixture.key") + " " + all.getProperty("fixture.key"));
        System.out.println(System.clearProperty("fixture.key") + " " + System.getProperty("fixture.key"));
        System.out.println(System.clearProperty("fixture.key"));

        Properties replacement = new Properties();
        replacement.setProperty("only.key", "v");
        System.setProperties(replacement);
        System.out.println(System.getProperty("only.key") + " " + System.getProperty("os.name"));
        System.setProperties(null);
        System.out.println(System.getProperty("only.key") + " "
                + System.getProperty("os.name").equals(all.getProperty("os.name")));

        Properties defaults = new Properties();
        defaults.setProperty("below", "d");
        Properties mixed = new Properties(defaults);
        mixed.setProperty("text", "t");
        mixed.put("number", 1);
        mixed.put(2, "two");
        mixed.put("below", 3);
        System.out.println(new java.util.TreeSet<>(mixed.stringPropertyNames()));

        // A relative path stays against the start directory, whatever the property says later.
        String start = System.getProperty("user.dir");
        System.setProperty("user.dir", "/elsewhere");
        System.out.println(new java.io.File("f").getAbsolutePath().equals(start + "/f") + " "
                + java.nio.file.Path.of("f").toAbsolutePath().toString().equals(start + "/f"));
        System.clearProperty("user.dir");
        System.out.println(new java.io.File("f").getAbsolutePath().equals(start + "/f") + " "
                + new java.io.File("").getAbsolutePath().equals(start));
        System.setProperty("user.dir", start);

        for (String bad : new String[] {null, ""}) {
            try {
                System.getProperty(bad);
            } catch (RuntimeException e) {
                System.out.println(e);
            }
            try {
                System.setProperty(bad, "x");
            } catch (RuntimeException e) {
                System.out.println(e);
            }
            try {
                System.clearProperty(bad);
            } catch (RuntimeException e) {
                System.out.println(e);
            }
        }
        try {
            System.setProperty("k", null);
        } catch (NullPointerException e) {
            System.out.println("setProperty null value: NullPointerException");
        }

        System.setProperty("fixture.int", "0x1F");
        System.setProperty("fixture.long", "-9000000000");
        System.setProperty("fixture.bool", "TRUE");
        System.setProperty("fixture.bad", "12x");
        System.out.println(Integer.getInteger("fixture.int") + " " + Integer.getInteger("fixture.bad", 7)
                + " " + Integer.getInteger("no.such.property") + " " + Integer.getInteger("", 3)
                + " " + Integer.getInteger(null, Integer.valueOf(4)));
        System.out.println(Long.getLong("fixture.long") + " " + Long.getLong("fixture.int", 1L)
                + " " + Long.getLong("fixture.bad", 2L) + " " + Long.getLong(null));
        System.out.println(Boolean.getBoolean("fixture.bool") + " " + Boolean.getBoolean("fixture.int")
                + " " + Boolean.getBoolean("") + " " + Boolean.getBoolean(null));

        System.out.println(System.getenv("BROLGA_FIXTURE_PLAIN"));
        System.out.println(System.getenv("BROLGA_FIXTURE_EQUALS"));
        System.out.println(System.getenv("BROLGA_FIXTURE_EMPTY").isEmpty());
        System.out.println(System.getenv("BROLGA_FIXTURE_MISSING"));
        Map<String, String> env = System.getenv();
        System.out.println(env.get("BROLGA_FIXTURE_PLAIN") + " " + env.containsKey("BROLGA_FIXTURE_EQUALS")
                + " " + env.containsKey("BROLGA_FIXTURE_MISSING"));
        System.out.println("PATH agrees: " + env.get("PATH").equals(System.getenv("PATH")));
        System.out.println("same map: " + (env == System.getenv()));
        try {
            env.put("A", "B");
        } catch (UnsupportedOperationException e) {
            System.out.println("environment is unmodifiable");
        }
        try {
            System.getenv(null);
        } catch (NullPointerException e) {
            System.out.println("getenv(null): NullPointerException");
        }
    }

    private static String escape(String value) {
        return value == null ? "null" : value.replace("\n", "\\n").replace("\r", "\\r");
    }
}
