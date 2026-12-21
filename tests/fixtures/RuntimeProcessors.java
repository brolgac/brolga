/**
 * `Runtime.availableProcessors` and `Runtime.gc`. With "count" it prints the count, which depends
 * on where it runs. With "collects" it prints whether `gc` freed a dropped array, which the JVM
 * does not promise.
 */
public class RuntimeProcessors {
    static final int PROCESSORS_IN_INITIALIZER = Runtime.getRuntime().availableProcessors();

    static byte[] held;

    public static void main(String[] args) {
        Runtime runtime = Runtime.getRuntime();
        if (args.length > 0 && args[0].equals("count")) {
            System.out.println(runtime.availableProcessors());
            return;
        }
        if (args.length > 0 && args[0].equals("collects")) {
            held = new byte[8 << 20];
            System.out.println(held.length);
            long before = used(runtime);
            held = null;
            runtime.gc();
            System.out.println(before - used(runtime) >= 8 << 20);
            return;
        }
        int processors = runtime.availableProcessors();
        System.out.println("at least one: " + (processors >= 1));
        System.out.println("stable: " + (processors == runtime.availableProcessors()));
        System.out.println("in initializer: " + (processors == PROCESSORS_IN_INITIALIZER));

        String[] kept = new String[2000];
        for (int i = 0; i < kept.length; i++) {
            kept[i] = "item " + i;
        }
        runtime.gc();
        runtime.gc();
        long length = 0;
        for (String item : kept) {
            length += item.length();
        }
        System.out.println("kept across gc: " + length);
    }

    private static long used(Runtime runtime) {
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
