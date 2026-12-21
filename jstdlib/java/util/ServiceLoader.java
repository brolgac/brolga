package java.util;

import java.util.function.Supplier;
import java.util.stream.Stream;
import brolga.internal.ServiceError;
import brolga.internal.ServiceFactory;

/**
 * Service providers listed in {@code META-INF/services} files on the class path. The compiler
 * reads the files and resolves each {@code load} call with a class literal to a table of
 * providers, so nothing is read at run time. Iterators and streams are lazy and keep separate
 * caches, as on the JVM: the iterator caches instances, the stream caches providers, and neither
 * caches errors.
 */
public final class ServiceLoader<S> implements Iterable<S> {
    /** A provider found by a stream, instantiated by {@link #get}. */
    public interface Provider<S> extends Supplier<S> {
        Class<? extends S> type();

        /** A new instance on every call. */
        @Override
        S get();
    }

    private final Class<S> service;
    /** {@link ServiceFactory} and {@link ServiceError} entries, in class path order. */
    private final Object[] entries;
    private ArrayList<S> instances = new ArrayList<>();
    /** The next entry the iterators read. */
    private int instanceCursor;
    private ArrayList<Provider<S>> providers = new ArrayList<>();
    /** The next entry the streams read. */
    private int providerCursor;
    /** Counts {@link #reload} calls; an iterator made before one throws. */
    private int generation;

    private ServiceLoader(Class<S> service, Object[] entries) {
        this.service = service;
        this.entries = entries;
    }

    /** The loader for {@code service} over the compiler's table of its providers. */
    public static <S> ServiceLoader<S> __jrtOf(Class<S> service, Object[] entries) {
        return new ServiceLoader<>(service, entries);
    }

    /** Class path providers are never installed, so this loader finds none. */
    public static <S> ServiceLoader<S> loadInstalled(Class<S> service) {
        Objects.requireNonNull(service);
        return new ServiceLoader<>(service, new Object[0]);
    }

    @Override
    public Iterator<S> iterator() {
        return new Iterator<S>() {
            private final int expected = generation;
            private int index;

            @Override
            public boolean hasNext() {
                checkGeneration(expected);
                return index < instances.size() || instanceCursor < entries.length;
            }

            @Override
            public S next() {
                checkGeneration(expected);
                if (index < instances.size()) {
                    return instances.get(index++);
                }
                if (instanceCursor >= entries.length) {
                    throw new NoSuchElementException();
                }
                Object entry = entries[instanceCursor++];
                if (entry instanceof ServiceError error) {
                    throw error.error(service);
                }
                S instance = create((ServiceFactory) entry);
                instances.add(instance);
                index++;
                return instance;
            }
        };
    }

    /** Finds providers as the terminal operation pulls them, so an error is thrown where the JVM throws it. */
    public Stream<Provider<S>> stream() {
        int expected = generation;
        // A stream made over a complete cache is empty if reload clears it before the first provider.
        boolean cached = providerCursor >= entries.length;
        return Stream.__jrtFromIterator(() -> new Iterator<Provider<S>>() {
            private int index;

            @Override
            public boolean hasNext() {
                if (cached && index == 0 && expected != generation) {
                    return false;
                }
                checkGeneration(expected);
                return provider(index) != null;
            }

            @Override
            public Provider<S> next() {
                checkGeneration(expected);
                Provider<S> next = provider(index);
                if (next == null) {
                    throw new NoSuchElementException();
                }
                index++;
                return next;
            }
        }, Spliterator.ORDERED);
    }

    private void checkGeneration(int expected) {
        if (expected != generation) {
            throw new ConcurrentModificationException();
        }
    }

    /** The first provider the iterator finds, instantiated. */
    public Optional<S> findFirst() {
        Iterator<S> iterator = iterator();
        return iterator.hasNext() ? Optional.of(iterator.next()) : Optional.empty();
    }

    /** Clears both caches, so providers are found and instantiated again. */
    public void reload() {
        instances = new ArrayList<>();
        instanceCursor = 0;
        providers = new ArrayList<>();
        providerCursor = 0;
        generation++;
    }

    @Override
    public String toString() {
        return "java.util.ServiceLoader[" + service.getName() + "]";
    }

    @SuppressWarnings("unchecked")
    private S create(ServiceFactory factory) {
        try {
            return (S) factory.create();
        } catch (Throwable t) {
            throw new ServiceConfigurationError(
                    service.getName() + ": Provider " + factory.type().getName() + " could not be instantiated", t);
        }
    }

    /** The provider at {@code index} of the stream cache, found now if needed; null past the end. */
    private Provider<S> provider(int index) {
        if (index < providers.size()) {
            return providers.get(index);
        }
        if (providerCursor >= entries.length) {
            return null;
        }
        Object entry = entries[providerCursor++];
        Provider<S> provider;
        if (entry instanceof ServiceError error) {
            if (!error.failsAtInstantiation()) {
                throw error.error(service);
            }
            provider = new FailingProvider(error);
        } else {
            provider = new FactoryProvider((ServiceFactory) entry);
        }
        providers.add(provider);
        return provider;
    }

    private final class FactoryProvider implements Provider<S> {
        private final ServiceFactory factory;

        FactoryProvider(ServiceFactory factory) {
            this.factory = factory;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<? extends S> type() {
            return (Class<? extends S>) factory.type();
        }

        @Override
        public S get() {
            return create(factory);
        }
    }

    /** A provider class that is found but cannot be instantiated. */
    private final class FailingProvider implements Provider<S> {
        private final ServiceError error;

        FailingProvider(ServiceError error) {
            this.error = error;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<? extends S> type() {
            return (Class<? extends S>) error.type();
        }

        @Override
        public S get() {
            throw error.error(service);
        }
    }
}
