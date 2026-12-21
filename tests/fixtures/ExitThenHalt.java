/** A worker's exit runs the hooks; a hook's halt ends the process with its own status. */
public class ExitThenHalt {
    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook halts with 7");
            System.out.flush();
            Runtime.getRuntime().halt(7);
        }));
        Thread w = new Thread(() -> {
            System.out.println("worker exits 3");
            System.exit(3);
        });
        w.start();
        w.join();
        System.out.println("never");
    }
}
