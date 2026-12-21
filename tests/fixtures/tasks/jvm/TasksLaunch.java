import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;

/**
 * Runs a task fixture's {@code main} on a virtual thread, as brolgac runs {@code main} as a task,
 * and reports an exception that escapes it as the JVM does for a platform {@code main}.
 */
public class TasksLaunch {
    public static void main(String[] args) throws Exception {
        Class<?> fixture = Class.forName(args[0]);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        Throwable[] failed = new Throwable[1];
        Thread.ofVirtual().name("main").start(() -> {
            try {
                fixture.getMethod("main", String[].class).invoke(null, (Object) rest);
            } catch (InvocationTargetException e) {
                failed[0] = e.getCause();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }).join();
        if (failed[0] != null) {
            Throwable thrown = failed[0];
            thrown.setStackTrace(belowMain(thrown.getStackTrace(), args[0]));
            System.err.print("Exception in thread \"main\" ");
            thrown.printStackTrace();
            System.exit(1);
        }
    }

    /** The frames down to the fixture's {@code main}, without the launcher's. */
    private static StackTraceElement[] belowMain(StackTraceElement[] frames, String fixture) {
        for (int i = frames.length - 1; i >= 0; i--) {
            if (frames[i].getClassName().equals(fixture) && frames[i].getMethodName().equals("main")) {
                return Arrays.copyOf(frames, i + 1);
            }
        }
        throw new AssertionError("no frame of " + fixture + ".main");
    }
}
