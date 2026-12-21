import java.lang.management.ManagementFactory;

/** Not planned: JMX and {@code java.lang.management} describe a JVM. */
public class Management {
    public static void main(String[] args) {
        System.out.println(ManagementFactory.getRuntimeMXBean().getUptime());
    }
}
