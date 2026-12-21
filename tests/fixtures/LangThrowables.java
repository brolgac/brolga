// The imported Error and exception classes, plus Runnable, AutoCloseable, Appendable and Void.
public class LangThrowables {
    static final class Resource implements AutoCloseable {
        private final String name;

        Resource(String name) {
            this.name = name;
        }

        @Override
        public void close() throws Exception {
            System.out.println("close " + name);
            if (name.equals("bad")) {
                throw new IllegalAccessException("cannot close " + name);
            }
        }
    }

    static final class Localized extends Exception {
        Localized(String message) {
            super(message);
        }

        @Override
        public String getLocalizedMessage() {
            return "localized " + getMessage();
        }
    }

    static final class Silent extends RuntimeException {
        Silent(String message) {
            super(message, null, false, false);
        }
    }

    static final class NullText extends RuntimeException {
        @Override
        public String toString() {
            return null;
        }
    }

    static void describe(Throwable t) {
        System.out.println(t + " | message=" + t.getMessage() + " | cause=" + t.getCause()
            + " | error=" + (t instanceof Error) + " linkage=" + (t instanceof LinkageError)
            + " vm=" + (t instanceof VirtualMachineError) + " reflective=" + (t instanceof ReflectiveOperationException)
            + " runtime=" + (t instanceof RuntimeException) + " incompatible=" + (t instanceof IncompatibleClassChangeError));
    }

    static void throwAndCatch(int which) {
        try {
            switch (which) {
                case 0: throw new AssertionError("plain");
                case 1: throw new ArrayStoreException("java.lang.Integer");
                case 2: throw new StringIndexOutOfBoundsException(7);
                case 3: throw new NumberFormatException("bad number");
                case 4: throw new NoSuchFieldError("field");
                case 5: throw new NoSuchMethodException("method");
                default: throw new InterruptedException("stop");
            }
        } catch (LinkageError e) {
            System.out.println("caught linkage " + e.getMessage());
        } catch (Error e) {
            System.out.println("caught error " + e.getMessage());
        } catch (IllegalArgumentException e) {
            System.out.println("caught illegal argument " + e.getMessage());
        } catch (IndexOutOfBoundsException e) {
            System.out.println("caught index " + e.getMessage());
        } catch (RuntimeException e) {
            System.out.println("caught runtime " + e.getMessage());
        } catch (ReflectiveOperationException e) {
            System.out.println("caught reflective " + e.getMessage());
        } catch (Exception e) {
            System.out.println("caught exception " + e.getMessage());
        }
    }

    static void throwables() {
        RuntimeException root = new IllegalStateException("root");
        Throwable[] all = {
            new Error(), new Error("e"), new Error("e", root), new Error(root),
            new AssertionError(), new AssertionError("text"), new AssertionError(42), new AssertionError(7L),
            new AssertionError(true), new AssertionError('c'), new AssertionError(1.5f), new AssertionError(2.5),
            new AssertionError((Object) root), new AssertionError("with cause", root), new AssertionError((Object) null),
            new LinkageError(), new LinkageError("l"), new LinkageError("l", root),
            new OutOfMemoryError(), new OutOfMemoryError("heap"),
            new StackOverflowError(), new StackOverflowError("deep"),
            new InternalError(), new InternalError("i"), new InternalError("i", root), new InternalError(root),
            new IncompatibleClassChangeError(), new IncompatibleClassChangeError("icce"),
            new NoSuchFieldError(), new NoSuchFieldError("f"),
            new NoSuchMethodError(), new NoSuchMethodError("m"),
            new AbstractMethodError(), new AbstractMethodError("a"),
            new NoClassDefFoundError(), new NoClassDefFoundError("C"),
            new IllegalAccessError(), new IllegalAccessError("ia"),
            new ExceptionInInitializerError(), new ExceptionInInitializerError("init"),
            new ExceptionInInitializerError(root),
            new NumberFormatException(), new NumberFormatException("n"),
            new ArrayStoreException(), new ArrayStoreException("s"),
            new StringIndexOutOfBoundsException(), new StringIndexOutOfBoundsException("x"),
            new StringIndexOutOfBoundsException(-3),
            new CloneNotSupportedException(), new CloneNotSupportedException("c"),
            new InterruptedException(), new InterruptedException("int"),
            new IllegalMonitorStateException(), new IllegalMonitorStateException("mon"),
            new SecurityException(), new SecurityException("sec"), new SecurityException("sec", root),
            new SecurityException(root),
            new ReflectiveOperationException(), new ReflectiveOperationException("r"),
            new ReflectiveOperationException("r", root), new ReflectiveOperationException(root),
            new ClassNotFoundException(), new ClassNotFoundException("cnf"), new ClassNotFoundException("cnf", root),
            new IllegalAccessException(), new IllegalAccessException("iae"),
            new InstantiationException(), new InstantiationException("ie"),
            new NoSuchFieldException(), new NoSuchFieldException("nsf"),
            new NoSuchMethodException(), new NoSuchMethodException("nsm"),
        };
        for (Throwable t : all) {
            describe(t);
        }
        ExceptionInInitializerError wrapped = new ExceptionInInitializerError(root);
        System.out.println("getException " + (wrapped.getException() == root));
        ClassNotFoundException cnf = new ClassNotFoundException("cnf", root);
        System.out.println("getException " + (cnf.getException() == root));
        AssertionError fromThrowable = new AssertionError((Object) root);
        System.out.println("assertion cause " + (fromThrowable.getCause() == root));
        for (int i = 0; i < 7; i++) {
            throwAndCatch(i);
        }
    }

    static void interfaces() throws Exception {
        int[] counter = {0};
        Runnable increment = () -> counter[0]++;
        Runnable twice = new Runnable() {
            @Override
            public void run() {
                increment.run();
                increment.run();
            }
        };
        increment.run();
        twice.run();
        System.out.println("counter " + counter[0]);

        AutoCloseable good = new Resource("good");
        good.close();
        try {
            new Resource("bad").close();
        } catch (IllegalAccessException e) {
            System.out.println("close failed " + e.getMessage());
        }
        AutoCloseable lambda = () -> System.out.println("lambda close");
        lambda.close();

        Appendable out = new StringBuilder("start");
        out.append(':').append("text").append("abcdef", 1, 3).append(null).append(null, 0, 2);
        System.out.println("appendable " + out);

        Void nothing = null;
        System.out.println("void " + nothing);
    }

    static void suppression() {
        try (Resource first = new Resource("first"); Resource bad = new Resource("bad")) {
            throw new IllegalStateException("body");
        } catch (Exception e) {
            Throwable[] suppressed = e.getSuppressed();
            System.out.println("primary " + e + " suppressed " + suppressed.length);
            for (Throwable s : suppressed) {
                System.out.println("  suppressed " + s);
            }
        }
        try (Resource bad = new Resource("bad")) {
            System.out.println("body runs");
        } catch (Exception e) {
            System.out.println("close only " + e + " suppressed " + e.getSuppressed().length);
        }

        Throwable many = new Exception("many");
        for (int i = 0; i < 5; i++) {
            many.addSuppressed(new Error("s" + i));
        }
        Throwable[] copy = many.getSuppressed();
        copy[0] = null;
        System.out.println("copies " + many.getSuppressed()[0] + " " + many.getSuppressed().length
            + " " + copy.getClass().getName() + " " + (many.getSuppressed() != many.getSuppressed()));

        Silent silent = new Silent("quiet");
        silent.addSuppressed(new Error("dropped"));
        System.out.println("disabled " + silent + " " + silent.getSuppressed().length);

        try {
            many.addSuppressed(many);
        } catch (IllegalArgumentException e) {
            System.out.println("self " + e + " cause " + e.getCause());
        }
        try {
            many.addSuppressed(null);
        } catch (NullPointerException e) {
            System.out.println("null " + e);
        }

        Localized localized = new Localized("text");
        System.out.println("localized " + localized + " | " + localized.getMessage()
            + " | " + new RuntimeException(localized).getMessage());
        System.out.println("serializable " + (localized instanceof java.io.Serializable)
            + " " + (new Error() instanceof java.io.Serializable));
        Object nullMessage = new Error((String) null);
        System.out.println("null message " + nullMessage + " " + ((Throwable) nullMessage).getLocalizedMessage());
    }

    static void classes() {
        Class<?> store = ArrayStoreException.class;
        Object asObject = Runnable.class;
        System.out.println("concat " + store);
        System.out.println("valueOf " + String.valueOf(asObject));
        System.out.println("toString " + store.toString() + " " + asObject.toString());
        System.out.println(asObject);
        System.out.println("names " + store.getName() + " " + Runnable.class.getName());

        System.out.println("arrays " + new int[0].getClass() + " " + new double[0].getClass()
            + " " + new String[0].getClass() + " " + new Runnable[0][0].getClass()
            + " " + new Resource[0].getClass().getSimpleName());
        System.out.println("nested " + Resource.class);
    }

    /** {@code initCause} once on {@code t}: what it returns or throws. */
    static void initCause(String what, Throwable t, Throwable cause) {
        try {
            System.out.println(what + " ok " + (t.initCause(cause) == t) + " cause " + t.getCause());
        } catch (RuntimeException e) {
            System.out.println(what + " " + e + " cause is t " + (e.getCause() == t));
        }
    }

    static void causes() {
        RuntimeException c = new RuntimeException("c");
        initCause("fresh", new RuntimeException("x"), c);
        initCause("constructor cause", new RuntimeException("x", c), c);
        initCause("constructor null cause", new RuntimeException("x", null), c);
        initCause("cause-only constructor", new Error((Throwable) null), null);
        initCause("full constructor", new Silent("quiet"), c);
        RuntimeException twice = new RuntimeException("x");
        twice.initCause(null);
        initCause("after initCause(null)", twice, c);
        RuntimeException self = new RuntimeException("x");
        initCause("self", self, self);
        initCause("self, then another", self, c);
        initCause("set, then self", self, self);
        initCause("named cause", new Exception("x"), new Localized("by name"));
        initCause("set, then named", new Exception("x", c), new Localized("by name"));
        initCause("set, then null text", new RuntimeException("x", c), new NullText());
        initCause("set, then null", new RuntimeException("x", c), null);
        RuntimeException cleared = new RuntimeException("y");
        cleared.initCause(null);
        initCause("after initCause(null), null text", cleared, new NullText());
    }

    public static void main(String[] args) throws Exception {
        classes();
        throwables();
        interfaces();
        suppression();
        causes();
    }
}
