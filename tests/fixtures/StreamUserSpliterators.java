import java.util.AbstractCollection;
import java.util.AbstractList;
import java.util.AbstractSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.Stack;
import java.util.TreeSet;
import java.util.Vector;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Streams of a program's collections read the spliterator() the collection declares. */
public class StreamUserSpliterators {
    /** Says which traversal method the pipeline used. */
    static final class Marked implements Spliterator<String> {
        private final Spliterator<String> base;

        Marked(String owner) {
            base = List.of(owner + "1", owner + "2").spliterator();
        }

        @Override
        public boolean tryAdvance(Consumer<? super String> action) {
            System.out.println("    tryAdvance");
            return base.tryAdvance(action);
        }

        @Override
        public void forEachRemaining(Consumer<? super String> action) {
            System.out.println("    forEachRemaining");
            base.forEachRemaining(action);
        }

        @Override
        public Spliterator<String> trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return base.estimateSize();
        }

        @Override
        public int characteristics() {
            return base.characteristics();
        }
    }

    static Spliterator<String> mine(String owner) {
        System.out.println("    " + owner + ".spliterator()");
        return new Marked(owner);
    }

    static final class InArrayList extends ArrayList<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("ArrayList");
        }
    }

    static final class InCollection extends AbstractCollection<String> {
        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("AbstractCollection");
        }
    }

    static final class InAbstractList extends AbstractList<String> {
        @Override
        public String get(int index) {
            return "element";
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("AbstractList");
        }
    }

    static final class InAbstractSet extends AbstractSet<String> {
        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("AbstractSet");
        }
    }

    static final class InHashSet extends HashSet<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("HashSet");
        }
    }

    static final class InLinkedHashSet extends LinkedHashSet<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("LinkedHashSet");
        }
    }

    static final class InLinkedList extends LinkedList<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("LinkedList");
        }
    }

    static final class InTreeSet extends TreeSet<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("TreeSet");
        }
    }

    static final class InArrayDeque extends ArrayDeque<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("ArrayDeque");
        }
    }

    static final class InVector extends Vector<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("Vector");
        }
    }

    static final class InStack extends Stack<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("Stack");
        }
    }

    /** The override comes from an interface's default method. */
    interface Declared extends Collection<String> {
        @Override
        default Spliterator<String> spliterator() {
            return mine("interface");
        }
    }

    static final class FromInterface extends AbstractCollection<String> implements Declared {
        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public Spliterator<String> spliterator() {
            return Declared.super.spliterator();
        }
    }

    /** A superclass's override. */
    static class Base extends ArrayList<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("superclass");
        }
    }

    static class Middle extends Base {
    }

    static final class Leaf extends Middle {
    }

    /** An interface's default that no class redeclares. */
    static final class DefaultOnly extends AbstractCollection<String> implements Declared {
        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }

        @Override
        public int size() {
            return 1;
        }
    }

    interface Listed extends List<String> {
        @Override
        default Spliterator<String> spliterator() {
            return mine("list interface");
        }
    }

    static final class FromListed extends AbstractList<String> implements Listed {
        @Override
        public String get(int index) {
            return "element";
        }

        @Override
        public int size() {
            return 1;
        }
    }

    interface Distinct extends Set<String> {
        @Override
        default Spliterator<String> spliterator() {
            return mine("set interface");
        }
    }

    static final class FromSetInterface extends AbstractSet<String> implements Distinct {
        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }

        @Override
        public int size() {
            return 1;
        }
    }

    /** An abstract class between the library class and the concrete one, with the override. */
    abstract static class AbstractWith extends ArrayList<String> {
        @Override
        public Spliterator<String> spliterator() {
            return mine("abstract superclass");
        }
    }

    static final class UnderAbstract extends AbstractWith {
    }

    /** An abstract class that only redeclares it, for the concrete class to write. */
    abstract static class Redeclares extends ArrayList<String> {
        @Override
        public abstract Spliterator<String> spliterator();
    }

    static final class Writes extends Redeclares {
        @Override
        public Spliterator<String> spliterator() {
            return mine("below an abstract redeclaration");
        }
    }

    /** A collection a lambda can be: every method but iterator() has a default. */
    interface Bag extends Collection<String> {
        @Override
        default int size() {
            return 1;
        }

        @Override
        default boolean isEmpty() {
            return false;
        }

        @Override
        default boolean contains(Object o) {
            return false;
        }

        @Override
        default Object[] toArray() {
            return new Object[0];
        }

        @Override
        default <T> T[] toArray(T[] a) {
            return a;
        }

        @Override
        default boolean add(String element) {
            return false;
        }

        @Override
        default boolean remove(Object o) {
            return false;
        }

        @Override
        default boolean containsAll(Collection<?> c) {
            return false;
        }

        @Override
        default boolean addAll(Collection<? extends String> c) {
            return false;
        }

        @Override
        default boolean removeAll(Collection<?> c) {
            return false;
        }

        @Override
        default boolean retainAll(Collection<?> c) {
            return false;
        }

        @Override
        default void clear() {
        }

        @Override
        default Spliterator<String> spliterator() {
            return mine("lambda");
        }
    }

    /** Its own stream() and its own spliterator(): parallelStream() still reads the spliterator. */
    static final class OwnStreamAndSpliterator extends ArrayList<String> {
        @Override
        public Stream<String> stream() {
            return Stream.of("own stream");
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("beside its own stream");
        }
    }

    /** The library superclass's spliterator() beats the interface's default. */
    static final class DefaultLoses extends ArrayList<String> implements Declared {
    }

    /** Its own stream() goes to the inherited one, which reads the override. */
    static final class CallsSuper extends ArrayList<String> {
        @Override
        public Stream<String> stream() {
            System.out.println("    stream()");
            return super.stream();
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("CallsSuper");
        }
    }

    static final class CallsSuperInHashSet extends HashSet<String> {
        @Override
        public Stream<String> stream() {
            return super.stream();
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("CallsSuperInHashSet");
        }
    }

    static final class CallsSuperInLinkedHashSet extends LinkedHashSet<String> {
        @Override
        public Stream<String> stream() {
            return super.stream();
        }

        @Override
        public Spliterator<String> spliterator() {
            return mine("CallsSuperInLinkedHashSet");
        }
    }

    /** super.stream() from a class with no override, under a subclass with one. */
    static class SuperThenOverride extends LinkedList<String> {
        @Override
        public Stream<String> stream() {
            return super.stream();
        }
    }

    static final class Overrides extends SuperThenOverride {
        @Override
        public Spliterator<String> spliterator() {
            return mine("below super.stream");
        }
    }

    /** parallelStream() does not go through an overridden stream(). */
    static final class OwnStreams extends ArrayList<String> {
        @Override
        public Stream<String> stream() {
            return Stream.of("own stream");
        }

        @Override
        public Stream<String> parallelStream() {
            return Stream.of("own parallel stream");
        }
    }

    static final class OnlyStream extends ArrayList<String> {
        @Override
        public Stream<String> stream() {
            return Stream.of("own stream");
        }
    }

    static void streams(String label, Collection<String> collection) {
        System.out.println(label);
        System.out.println("  stream");
        Stream<String> stream = collection.stream();
        System.out.println("  terminal");
        System.out.println("  " + stream.map(s -> s + "!").toList());
        System.out.println("  first " + collection.stream().findFirst().orElse("none"));
        System.out.println("  count " + collection.stream().count());
        Stream<String> parallel = collection.parallelStream();
        System.out.println("  parallel " + parallel.isParallel() + " " + parallel.toList());
    }

    static void caught(Runnable action) {
        try {
            action.run();
            System.out.println("  no exception");
        } catch (RuntimeException e) {
            System.out.println("  " + e.getClass().getSimpleName());
        }
    }

    /** A subclass with no override. */
    static void inherited(String label, Collection<String> c) {
        c.add("b");
        c.add("a");
        c.add("c");
        System.out.println(label + " " + c.stream().toList() + " " + c.parallelStream().toList()
                + " " + c.stream().sorted().toList() + " " + c.stream().count());
        Stream<String> bound = c.stream();
        c.add("d");
        System.out.println("  added before the terminal operation " + bound.toList().size());
    }

    /** How far a stream of such a subclass gets when the collection changes under it. */
    static void changed(Collection<String> c) {
        List<String> seen = new ArrayList<>();
        caught(() -> c.stream().forEach(s -> {
            seen.add(s);
            if (seen.size() == 1) {
                c.add("e");
            }
        }));
        System.out.println("  saw " + seen.size());
        seen.clear();
        caught(() -> c.stream().anyMatch(s -> {
            seen.add(s);
            if (seen.size() == 1) {
                c.add("f");
            }
            return false;
        }));
        System.out.println("  saw " + seen.size() + " before stopping");
    }

    public static void main(String[] args) {
        InArrayList list = new InArrayList();
        list.add("element");
        streams("extends ArrayList", list);
        streams("extends AbstractCollection", new InCollection());
        streams("extends AbstractList", new InAbstractList());
        streams("extends AbstractSet", new InAbstractSet());
        streams("extends HashSet", new InHashSet());
        streams("extends LinkedHashSet", new InLinkedHashSet());
        streams("extends LinkedList", new InLinkedList());
        streams("extends TreeSet", new InTreeSet());
        streams("extends ArrayDeque", new InArrayDeque());
        streams("extends Vector", new InVector());
        streams("extends Stack", new InStack());
        streams("interface default", new FromInterface());
        streams("calls super.stream", new CallsSuper());
        streams("calls super.stream in a HashSet", new CallsSuperInHashSet());
        streams("calls super.stream in a LinkedHashSet", new CallsSuperInLinkedHashSet());
        streams("override below super.stream", new Overrides());
        streams("own stream and parallelStream", new OwnStreams());

        streams("inherited from a superclass", new Leaf());
        streams("inherited default", new DefaultOnly());
        streams("inherited list default", new FromListed());
        Collection<String> anonymous = new HashSet<>() {
            @Override
            public Spliterator<String> spliterator() {
                return mine("anonymous");
            }
        };
        streams("anonymous class", anonymous);
        DefaultLoses loses = new DefaultLoses();
        loses.add("element");
        streams("library method over a default", loses);

        streams("inherited set default", new FromSetInterface());
        streams("under an abstract class", new UnderAbstract());
        streams("below an abstract redeclaration", new Writes());
        Bag bag = () -> List.of("element").iterator();
        streams("lambda", bag);
        streams("own stream and spliterator", new OwnStreamAndSpliterator());

        OnlyStream only = new OnlyStream();
        only.add("element");
        streams("own stream only", only);

        System.out.println("wrapped");
        System.out.println("  " + Collections.unmodifiableCollection(list).stream().toList());
        System.out.println("  " + Collections.unmodifiableList(list).parallelStream().toList());
        System.out.println("  " + Collections.synchronizedList(list).stream().toList());
        System.out.println("  " + Collections.synchronizedCollection(list).parallelStream().toList());
        System.out.println("  " + Collections.checkedList(list, String.class).stream().toList());
        System.out.println("  " + Collections.checkedCollection(list, String.class).parallelStream().toList());
        System.out.println("  " + Collections.unmodifiableSet(new InHashSet()).stream().toList());
        System.out.println("  " + Stream.concat(list.stream(), Stream.of("z")).toList());
        System.out.println("  " + Collections.unmodifiableList(new OwnStreams()).parallelStream().toList());
        System.out.println("  " + Collections.synchronizedList(new OwnStreams()).stream().toList());

        // A view of such a collection reads the elements, not the override.
        System.out.println("views " + list.subList(0, 1).stream().toList() + " " + list.reversed().stream().toList());

        Collection<String> arrayList = new ArrayList<>() { };
        inherited("ArrayList subclass", arrayList);
        changed(arrayList);
        Collection<String> linkedList = new LinkedList<>() { };
        inherited("LinkedList subclass", linkedList);
        changed(linkedList);
        Collection<String> hashSet = new HashSet<>() { };
        inherited("HashSet subclass", hashSet);
        changed(hashSet);
        Collection<String> linkedHashSet = new LinkedHashSet<>() { };
        inherited("LinkedHashSet subclass", linkedHashSet);
        changed(linkedHashSet);
        inherited("TreeSet subclass", new TreeSet<>() { });
        inherited("ArrayDeque subclass", new ArrayDeque<>() { });
        inherited("PriorityQueue subclass", new PriorityQueue<>() { });
        inherited("Vector subclass", new Vector<>() { });
        inherited("Stack subclass", new Stack<>() { });

        System.out.println("library");
        List<Collection<String>> library = List.of(
                new ArrayList<>(), new LinkedList<>(), new HashSet<>(), new LinkedHashSet<>(), new TreeSet<>(),
                new ArrayDeque<>(), new PriorityQueue<>(), new Vector<>(), new Stack<>());
        for (Collection<String> c : library) {
            c.addAll(Arrays.asList("b", "a", "c"));
            System.out.println("  " + c.stream().toList() + " " + c.parallelStream().sorted().toList()
                    + " " + c.parallelStream().isParallel() + " " + c.stream().isParallel());
        }
    }
}
