import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** {@code super.} calls of the methods of {@code Object} that the compiler handles itself. */
public class SuperObjectMethods {
    interface Root {
    }

    interface Tagged extends Root {
        default Class<?> rootClass() {
            return Root.super.getClass();
        }

        default boolean isLeaf() {
            return Root.super.getClass() == Leaf.class;
        }

        default boolean sameClassAs(Object other) {
            return Root.super.getClass() == other.getClass();
        }

        default Supplier<Class<?>> laterRootClass() {
            return () -> Root.super.getClass();
        }

        default int rootHash() {
            return Root.super.hashCode();
        }

        default boolean rootEquals(Object other) {
            return Root.super.equals(other);
        }

        default String rootString() {
            return Root.super.toString();
        }

        default void rootWait() throws InterruptedException {
            synchronized (this) {
                Root.super.wait(1);
                Root.super.wait(0, 1);
            }
        }

        default void rootNotify() {
            Root.super.notify();
        }

        default void rootNotifyAll() {
            synchronized (this) {
                Root.super.notifyAll();
            }
        }
    }

    static final class Leaf implements Tagged {
    }

    static class Parent {
    }

    static final class Child extends Parent implements Cloneable {
        int field = 5;

        boolean isChild() {
            return super.getClass() == Child.class;
        }

        boolean isNotChild() {
            return super.getClass() != Child.class;
        }

        boolean isParent() {
            return Parent.class == super.getClass();
        }

        boolean sameAs(Object other) {
            return super.getClass() == other.getClass();
        }

        boolean reversed(Object other) {
            return other.getClass() == super.getClass();
        }

        boolean twice() {
            return super.getClass() == super.getClass();
        }

        Class<?> alone() {
            return super.getClass();
        }

        BooleanSupplier lambda() {
            return () -> super.getClass() == Child.class;
        }

        Supplier<Class<?>> reference() {
            return super::getClass;
        }

        IntSupplier hashReference() {
            return super::hashCode;
        }

        Predicate<Object> equalsReference() {
            return super::equals;
        }

        Supplier<String> stringReference() {
            return super::toString;
        }

        Runnable notifyReference() {
            return super::notify;
        }

        int superHash() {
            return super.hashCode();
        }

        boolean superEquals(Object other) {
            return super.equals(other);
        }

        String superString() {
            return super.toString();
        }

        Child superClone() throws CloneNotSupportedException {
            return (Child) super.clone();
        }

        void superWait() throws InterruptedException {
            synchronized (this) {
                super.wait(1);
                super.wait(1, 1);
            }
        }

        void superNotify() {
            synchronized (this) {
                super.notify();
                super.notifyAll();
            }
        }

        final class Inner {
            boolean outerIsChild() {
                return Child.super.getClass() == Child.class;
            }

            Class<?> outerClass() {
                return Child.super.getClass();
            }

            int outerHash() {
                return Child.super.hashCode();
            }

            void outerNotify() {
                synchronized (Child.this) {
                    Child.super.notify();
                }
            }
        }
    }

    /** Overrides what it then calls on {@code super}, so a dispatched call would show. */
    static class Loud {
        @Override
        public int hashCode() {
            return 7;
        }

        @Override
        public boolean equals(Object other) {
            return true;
        }

        @Override
        public String toString() {
            return "loud";
        }

        boolean bypassesHash() {
            return super.hashCode() == System.identityHashCode(this) && hashCode() == 7;
        }

        boolean bypassesEquals() {
            return super.equals(this) && !super.equals(new Loud());
        }

        boolean bypassesString() {
            return super.toString().startsWith("SuperObjectMethods$Loud@");
        }

        boolean isLoud() {
            return super.getClass() == Loud.class;
        }
    }

    static final class Louder extends Loud {
        boolean inheritsOverride() {
            return super.hashCode() == 7 && super.toString().equals("loud");
        }
    }

    enum Kind {
        PLAIN,
        SPECIAL {
        };

        boolean isDeclared() {
            return super.getClass() == Kind.class;
        }
    }

    record Point(int x) {
        boolean isPoint() {
            return super.getClass() == Point.class;
        }
    }

    static final class Failure extends RuntimeException {
        boolean isFailure() {
            return super.getClass() == Failure.class;
        }
    }

    static final class Waiter {
        void unownedWait() throws InterruptedException {
            super.wait();
        }

        void unownedNotify() {
            super.notify();
        }

        void negativeWait() throws InterruptedException {
            synchronized (this) {
                super.wait(-1);
            }
        }

        void interruptedWait() throws InterruptedException {
            synchronized (this) {
                Thread.currentThread().interrupt();
                super.wait();
            }
        }
    }

    interface Waiting {
        void run() throws InterruptedException;
    }

    static void attempt(String name, Waiting action) {
        try {
            action.run();
            System.out.println(name + " returned");
        } catch (InterruptedException e) {
            System.out.println(name + " " + e.getClass().getName());
        } catch (RuntimeException e) {
            System.out.println(name + " " + e.getClass().getName());
        }
    }

    public static void main(String[] args) throws Exception {
        Child child = new Child();
        Parent parent = new Parent();
        System.out.println("child " + child.isChild() + " " + child.isNotChild() + " " + child.isParent());
        System.out.println("pairs " + child.sameAs(child) + " " + child.sameAs(parent) + " "
                + child.reversed(new Child()) + " " + child.reversed("x") + " " + child.twice());
        System.out.println("alone " + child.alone().getName());
        System.out.println("lambda " + child.lambda().getAsBoolean() + " " + child.reference().get().getName());
        Child.Inner inner = child.new Inner();
        System.out.println("inner " + inner.outerIsChild() + " " + inner.outerClass().getName() + " "
                + (inner.outerHash() == child.hashCode()));
        inner.outerNotify();

        System.out.println("hash " + (child.superHash() == System.identityHashCode(child)) + " "
                + (child.hashReference().getAsInt() == child.superHash()));
        System.out.println("equals " + child.superEquals(child) + " " + child.superEquals(parent) + " "
                + child.equalsReference().test(child) + " " + child.equalsReference().test(null));
        System.out.println("string " + child.superString().startsWith("SuperObjectMethods$Child@") + " "
                + child.stringReference().get().equals(child.superString()));
        Child copy = child.superClone();
        System.out.println("clone " + (copy != child) + " " + copy.field + " " + copy.isChild());
        child.superWait();
        child.superNotify();
        synchronized (child) {
            child.notifyReference().run();
        }
        System.out.println("waited");

        Leaf leaf = new Leaf();
        System.out.println("root " + leaf.rootClass().getName() + " " + leaf.isLeaf() + " "
                + leaf.sameClassAs(new Leaf()) + " " + leaf.sameClassAs(child) + " "
                + leaf.laterRootClass().get().getName());
        System.out.println("root object " + (leaf.rootHash() == leaf.hashCode()) + " " + leaf.rootEquals(leaf)
                + " " + leaf.rootEquals(child) + " " + leaf.rootString().startsWith("SuperObjectMethods$Leaf@"));
        leaf.rootWait();
        leaf.rootNotifyAll();
        attempt("root notify without the monitor", leaf::rootNotify);

        Loud loud = new Louder();
        System.out.println("loud " + loud.bypassesEquals() + " " + loud.isLoud() + " " + new Loud().isLoud()
                + " " + new Loud().bypassesHash() + " " + new Loud().bypassesString()
                + " " + new Louder().inheritsOverride());
        System.out.println("kinds " + Kind.PLAIN.isDeclared() + " " + Kind.SPECIAL.isDeclared() + " "
                + new Point(1).isPoint() + " " + new Failure().isFailure());

        Waiter waiter = new Waiter();
        attempt("wait without the monitor", waiter::unownedWait);
        attempt("notify without the monitor", waiter::unownedNotify);
        attempt("negative timeout", waiter::negativeWait);
        attempt("interrupted wait", waiter::interruptedWait);
        System.out.println("interrupted " + Thread.currentThread().isInterrupted());
    }
}
