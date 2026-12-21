import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Two threads load class bundles at once, and each bundle's constructor yields until the other
 * thread is inside its own load. Each thread still finds its own bundle chain: the French bundle
 * and the root bundle that is its parent. A thread that fails prints its exception and releases
 * the other, so a failure never becomes a hang.
 */
public class BundleThreads {
    static volatile boolean firstInside;
    static volatile boolean secondInside;
    static volatile boolean firstDone;

    public static class A extends ListResourceBundle {
        @Override
        protected Object[][] getContents() {
            return new Object[][] {{"root", "a-root"}};
        }
    }

    public static class A_fr extends ListResourceBundle {
        public A_fr() {
            firstInside = true;
            while (!secondInside) {
                Thread.yield();
            }
        }

        @Override
        protected Object[][] getContents() {
            return new Object[][] {{"fr", "a-fr"}};
        }
    }

    public static class B extends ListResourceBundle {
        public B() {
            secondInside = true;
            while (!firstDone) {
                Thread.yield();
            }
        }

        @Override
        protected Object[][] getContents() {
            return new Object[][] {{"root", "b-root"}};
        }
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            Thread first = Thread.ofVirtual().start(() -> {
                try {
                    ResourceBundle a = ResourceBundle.getBundle("BundleThreads$A", Locale.FRENCH);
                    System.out.println("first: " + a.getString("fr") + " " + a.getString("root"));
                } catch (RuntimeException e) {
                    System.out.println("first: " + e);
                } finally {
                    firstInside = true;
                    secondInside = true;
                    firstDone = true;
                }
            });
            while (!firstInside) {
                Thread.yield();
            }
            Thread second = Thread.ofVirtual().start(() -> {
                try {
                    ResourceBundle b = ResourceBundle.getBundle("BundleThreads$B", Locale.FRENCH);
                    System.out.println("second: " + b.getString("root"));
                } catch (RuntimeException e) {
                    System.out.println("second: " + e);
                } finally {
                    secondInside = true;
                }
            });
            try {
                first.join();
                second.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
