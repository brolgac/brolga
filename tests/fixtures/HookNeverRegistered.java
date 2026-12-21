/**
 * The hooks' code is reachable and no hook is registered, so no {@code Thread} is ever made.
 * {@code main} returning, or {@code exit} when {@code HOOK_EXIT} is set, ends the program without
 * running it.
 */
public class HookNeverRegistered {
    public static void main(String[] args) {
        if (System.getenv("HOOK_REGISTER") != null) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        }
        System.out.println("main ends");
        if (System.getenv("HOOK_EXIT") != null) {
            System.exit(0);
        }
    }
}
