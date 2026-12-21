/** Not planned: agents and instrumentation need a JVM to transform classes in. */
public class Instrumentation {
    public static void premain(String args, java.lang.instrument.Instrumentation inst) {
        System.out.println(inst.isRedefineClassesSupported());
    }

    public static void main(String[] args) {
        premain(null, null);
    }
}
