import java.lang.invoke.MethodHandles;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.RecursiveTask;
import java.util.function.Supplier;

/**
 * Each nested class is a program of its own that comes to a fork/join class by one route, and by
 * no method of one. It then shows which pool and thread run asynchronous work.
 */
public class ForkJoinClassRoutes {
    /** Names no route, so this program alone says nothing about fork/join. */
    public static void main(String[] args) {
        System.out.println("each nested class is a program");
    }

    static class Workers extends ForkJoinWorkerThread {
        Workers(ForkJoinPool pool) {
            super(pool);
        }
    }

    static class Deep extends Workers {
        Deep(ForkJoinPool pool) {
            super(pool);
        }
    }

    static class Pool extends ForkJoinPool {
    }

    abstract static class Raw extends ForkJoinTask<Void> {
    }

    abstract static class Sum extends RecursiveTask<Integer> {
        static class Member {
        }

        static Object local() {
            class Local {
            }
            return new Local();
        }

        static Class<?> walked() {
            return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
                    .walk(frames -> frames.findFirst().orElseThrow().getDeclaringClass());
        }

        static Class<?> lookedUp() {
            return MethodHandles.lookup().lookupClass();
        }
    }

    abstract static class Act extends RecursiveAction {
    }

    static class Blocker implements ForkJoinPool.ManagedBlocker {
        @Override
        public boolean isReleasable() {
            return true;
        }

        @Override
        public boolean block() {
            return true;
        }
    }

    abstract static class Blocking implements ForkJoinPool.ManagedBlocker {
    }

    interface Factory extends ForkJoinPool.ForkJoinWorkerThreadFactory {
    }

    @SuppressWarnings("serial")
    static class Holds extends ArrayList<Deep> {
    }

    @SuppressWarnings("serial")
    static class HoldsArrays extends ArrayList<Sum[][]> {
    }

    @SuppressWarnings("serial")
    static class HoldsBounded extends ArrayList<Supplier<? extends Act>> {
    }

    @SuppressWarnings("serial")
    static class HoldsMore extends Holds {
    }

    abstract static class Supplies implements Supplier<Pool> {
    }

    static class Bounded<T extends Raw> {
    }

    @SuppressWarnings("serial")
    static <T extends Deep> Object generic() {
        class Generic extends ArrayList<T> {
        }
        return new Generic();
    }

    static class Outer<T extends Sum> {
        @SuppressWarnings("serial")
        class Inner extends ArrayList<T> {
        }
    }

    static Object opaque(Object value) {
        return value;
    }

    static void show(Object found) throws Exception {
        System.out.println(CompletableFuture.supplyAsync(
                () -> Thread.currentThread().getClass().getSimpleName()
                        .endsWith("ForkJoinWorkerThread")).get());
        System.out.println(new CompletableFuture<>().defaultExecutor().getClass().getSimpleName());
    }

    public static class DirectWorker {
        public static void main(String[] args) throws Exception {
            show(Workers.class.getSuperclass());
        }
    }

    public static class DeepWorker {
        public static void main(String[] args) throws Exception {
            show(Deep.class.getSuperclass().getSuperclass());
        }
    }

    public static class PoolSubclass {
        public static void main(String[] args) throws Exception {
            show(Pool.class.getSuperclass());
        }
    }

    public static class TaskSubclass {
        public static void main(String[] args) throws Exception {
            show(Raw.class.getSuperclass());
        }
    }

    public static class ResultTask {
        public static void main(String[] args) throws Exception {
            show(Sum.class.getSuperclass());
        }
    }

    public static class ActionTask {
        public static void main(String[] args) throws Exception {
            show(Act.class.getSuperclass());
        }
    }

    public static class Cast {
        public static void main(String[] args) throws Exception {
            Object o = opaque(null); show((Deep) o);
        }
    }

    public static class ArrayLiteral {
        public static void main(String[] args) throws Exception {
            show(Deep[][].class.getComponentType());
        }
    }

    public static class ArrayTest {
        public static void main(String[] args) throws Exception {
            show(opaque("text") instanceof Sum[]);
        }
    }

    public static class NewArray {
        public static void main(String[] args) throws Exception {
            show(new Act[0]);
        }
    }

    public static class MultiNewArray {
        public static void main(String[] args) throws Exception {
            show(new Pool[1][1]);
        }
    }

    public static class PatternSwitch {
        public static void main(String[] args) throws Exception {
            show(switch (opaque("text")) { case Deep d -> "deep"; default -> "other"; });
        }
    }

    public static class NestedInterface {
        public static void main(String[] args) throws Exception {
            show(Blocking.class.getInterfaces()[0]);
        }
    }

    public static class InterfaceExtending {
        public static void main(String[] args) throws Exception {
            show(Factory.class);
        }
    }

    public static class Implementer {
        public static void main(String[] args) throws Exception {
            show(new Blocker().getClass().getInterfaces()[0].getDeclaringClass());
        }
    }

    public static class Lambda {
        public static void main(String[] args) throws Exception {
            ForkJoinPool.ForkJoinWorkerThreadFactory f = p -> null; show(opaque(f).getClass().getInterfaces()[0].getDeclaringClass());
        }
    }

    public static class SuperArgument {
        public static void main(String[] args) throws Exception {
            show(Holds.class.getGenericSuperclass());
        }
    }

    public static class InterfaceArgument {
        public static void main(String[] args) throws Exception {
            show(Supplies.class.getGenericInterfaces()[0]);
        }
    }

    public static class ArrayArgument {
        public static void main(String[] args) throws Exception {
            show(HoldsArrays.class.getGenericSuperclass());
        }
    }

    public static class Wildcard {
        public static void main(String[] args) throws Exception {
            show(HoldsBounded.class.getGenericSuperclass());
        }
    }

    public static class TypeBound {
        public static void main(String[] args) throws Exception {
            show(Bounded.class.getTypeParameters()[0].getBounds()[0]);
        }
    }

    public static class InheritedArgument {
        public static void main(String[] args) throws Exception {
            show(HoldsMore.class.getSuperclass().getGenericSuperclass());
        }
    }

    public static class MemberOfSubclass {
        public static void main(String[] args) throws Exception {
            show(Sum.Member.class.getEnclosingClass().getSuperclass());
        }
    }

    public static class DeclaredInSubclass {
        public static void main(String[] args) throws Exception {
            show(Sum.local().getClass().getEnclosingClass().getSuperclass());
        }
    }

    public static class MethodBound {
        public static void main(String[] args) throws Exception {
            show(((ParameterizedType) generic().getClass().getGenericSuperclass()).getActualTypeArguments()[0]);
        }
    }

    public static class OuterBound {
        public static void main(String[] args) throws Exception {
            show(Outer.Inner.class.getGenericSuperclass());
        }
    }

    public static class Walked {
        public static void main(String[] args) throws Exception {
            show(Sum.walked().getSuperclass());
        }
    }

    public static class LookedUp {
        public static void main(String[] args) throws Exception {
            show(Sum.lookedUp().getSuperclass());
        }
    }

    public static class InstanceOf {
        public static void main(String[] args) throws Exception {
            show(opaque("text") instanceof Deep);
        }
    }
}
