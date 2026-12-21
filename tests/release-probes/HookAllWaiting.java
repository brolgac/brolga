// Every thread waits and a hook is registered.
public class HookAllWaiting {
    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook ran")));
        Object gate = new Object();
        System.out.println("ready");
        synchronized (gate) {
            gate.wait();
        }
    }
}
