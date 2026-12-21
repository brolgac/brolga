import java.io.File;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.Properties;
import java.util.TimeZone;

/**
 * What {@code JAVA_TOOL_OPTIONS} changed, printed from the program's side: the properties it
 * set, the ones the JVM keeps whatever it says, and the behaviour each platform property drives.
 */
public class JavaToolOptions {
    static final String[] PROBES = {"x", "y", "z", "w", "p q", "user.name", "user.home", "os.name", "path.separator"};

    /** Properties the JVM defines for itself and keeps against {@code -D}. */
    static final String[] FIXED = {
        "java.version", "java.specification.version", "java.vm.name", "java.vendor", "java.class.version",
        "native.encoding",
    };

    public static void main(String[] args) throws Exception {
        Properties props = System.getProperties();
        for (String name : PROBES) {
            System.out.println(name + " = " + show(props.getProperty(name)));
        }
        System.out.println("empty name = " + (props.containsKey("") ? show(props.getProperty("")) : "absent"));
        for (String name : FIXED) {
            System.out.println(name + " is ZZ: " + "ZZ".equals(System.getProperty(name)));
        }
        String tool = System.getenv("JAVA_TOOL_OPTIONS");
        if (tool != null && tool.contains("-Xmx")) {
            System.out.println("maxMemory = " + Runtime.getRuntime().maxMemory());
        }
        System.out.println("charset = " + Charset.defaultCharset());
        System.out.println("locale = " + Locale.getDefault());
        System.out.println("timezone = " + TimeZone.getDefault().getID());
        System.out.println("temporary folder = " + props.getProperty("java.io.tmpdir"));
        System.out.println("user.dir = " + props.getProperty("user.dir"));
        System.out.println("relative = " + new File("relative").getAbsolutePath());
    }

    static String show(String text) {
        return text == null ? "<null>" : "[" + text.replace("\n", "\\n").replace("\r", "\\r") + "]";
    }
}
