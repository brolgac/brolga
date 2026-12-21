import java.io.CharConversionException;
import java.io.IOError;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.InvalidObjectException;
import java.io.ObjectStreamException;
import java.io.StreamCorruptedException;
import java.security.AccessController;
import java.security.PrivilegedAction;
import java.security.PrivilegedActionException;
import java.security.PrivilegedExceptionAction;

/**
 * Small exception classes from java.io, java.lang and java.security, and AccessController's
 * doPrivileged. An implicit NullPointerException prints without its message.
 */
public class SmallExceptions {
    interface Step {
        Object run() throws Throwable;
    }

    static String describe(Throwable t) {
        if (t instanceof NullPointerException && (t.getMessage() == null || t.getMessage().startsWith("Cannot "))) {
            return t.getClass().getName();
        }
        return t.getClass().getName() + ": " + t.getMessage();
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Throwable t) {
            System.out.println(label + ": threw " + describe(t));
        }
    }

    static String chain(Throwable t) {
        StringBuilder sb = new StringBuilder();
        sb.append(t).append(" | message=").append(t.getMessage()).append(" | local=").append(t.getLocalizedMessage());
        for (Throwable c = t.getCause(); c != null; c = c.getCause()) {
            sb.append(" | cause=").append(c);
        }
        return sb.toString();
    }

    static String ancestry(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Class<?> c = t.getClass(); c != Object.class; c = c.getSuperclass()) {
            sb.append(c.getSimpleName()).append(c.getSuperclass() == Object.class ? "" : " < ");
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        IOException io = new IOException("disk");
        show("InvalidObjectException", () -> chain(new InvalidObjectException("bad")));
        show("InvalidObjectException cause", () -> chain(new InvalidObjectException("bad", io)));
        show("InvalidObjectException null", () -> chain(new InvalidObjectException(null)));
        show("InvalidObjectException ancestry", () -> ancestry(new InvalidObjectException("x")));
        show("InvalidObjectException as ObjectStreamException", () -> {
            try {
                throw new InvalidObjectException("caught");
            } catch (ObjectStreamException e) {
                return "caught " + e.getMessage();
            }
        });
        show("ObjectStreamException subclass", () -> {
            class Mine extends ObjectStreamException {
                Mine(String m) {
                    super(m);
                }

                Mine() {
                    super();
                }

                Mine(Throwable c) {
                    super(c);
                }

                Mine(String m, Throwable c) {
                    super(m, c);
                }
            }
            return chain(new Mine("m")) + " / " + chain(new Mine()) + " / " + chain(new Mine(io)) + " / " + chain(new Mine("m", io));
        });
        show("InvalidClassException reason", () -> {
            InvalidClassException e = new InvalidClassException("no class");
            return chain(e) + " | classname=" + e.classname;
        });
        show("InvalidClassException classname", () -> {
            InvalidClassException e = new InvalidClassException("com.example.Foo", "serial mismatch");
            return chain(e) + " | classname=" + e.classname;
        });
        show("InvalidClassException null message", () -> chain(new InvalidClassException("com.example.Foo", (String) null)));
        show("InvalidClassException cause", () -> chain(new InvalidClassException("why", io)));
        show("InvalidClassException all", () -> chain(new InvalidClassException("C", "why", io)));
        show("InvalidClassException field set", () -> {
            InvalidClassException e = new InvalidClassException("why");
            e.classname = "Later";
            return e.getMessage();
        });
        show("InvalidClassException ancestry", () -> ancestry(new InvalidClassException("x")));
        show("StreamCorruptedException", () -> chain(new StreamCorruptedException()) + " / " + chain(new StreamCorruptedException("bad header")));
        show("StreamCorruptedException ancestry", () -> ancestry(new StreamCorruptedException()));
        show("CharConversionException", () -> chain(new CharConversionException()) + " / " + chain(new CharConversionException("bad char")));
        show("CharConversionException ancestry", () -> ancestry(new CharConversionException()));
        show("IOError", () -> chain(new IOError(io)));
        show("IOError null", () -> chain(new IOError(null)));
        show("IOError ancestry", () -> ancestry(new IOError(null)));
        show("InstantiationError", () -> chain(new InstantiationError()) + " / " + chain(new InstantiationError("abstract")));
        show("InstantiationError ancestry", () -> ancestry(new InstantiationError()));
        show("UnsatisfiedLinkError", () -> chain(new UnsatisfiedLinkError()) + " / " + chain(new UnsatisfiedLinkError("no lib")));
        show("UnsatisfiedLinkError ancestry", () -> ancestry(new UnsatisfiedLinkError()));
        show("TypeNotPresentException", () -> {
            TypeNotPresentException e = new TypeNotPresentException("com.example.Gone", io);
            return chain(e) + " | typeName=" + e.typeName();
        });
        show("TypeNotPresentException no cause", () -> {
            TypeNotPresentException e = new TypeNotPresentException("Gone", null);
            return chain(e) + " | typeName=" + e.typeName();
        });
        show("TypeNotPresentException null name", () -> chain(new TypeNotPresentException(null, null)));
        show("TypeNotPresentException ancestry", () -> ancestry(new TypeNotPresentException("t", null)));
        show("IllegalCallerException", () -> chain(new IllegalCallerException()) + " / " + chain(new IllegalCallerException("who")) + " / "
                + chain(new IllegalCallerException("who", io)) + " / " + chain(new IllegalCallerException(io)));
        show("IllegalCallerException null cause", () -> chain(new IllegalCallerException((Throwable) null)));
        show("IllegalCallerException ancestry", () -> ancestry(new IllegalCallerException()));

        show("PrivilegedActionException", () -> {
            PrivilegedActionException e = new PrivilegedActionException(io);
            return chain(e) + " | exception=" + e.getException() + " | same=" + (e.getException() == e.getCause());
        });
        show("PrivilegedActionException null", () -> {
            PrivilegedActionException e = new PrivilegedActionException(null);
            return chain(e) + " | exception=" + e.getException();
        });
        show("PrivilegedActionException ancestry", () -> ancestry(new PrivilegedActionException(io)));
        show("doPrivileged", () -> AccessController.doPrivileged((PrivilegedAction<String>) () -> "ran"));
        show("doPrivileged null result", () -> AccessController.doPrivileged((PrivilegedAction<Object>) () -> null));
        show("doPrivileged unchecked", () -> AccessController.doPrivileged((PrivilegedAction<Object>) () -> {
            throw new IllegalStateException("inside");
        }));
        show("doPrivileged error", () -> AccessController.doPrivileged((PrivilegedAction<Object>) () -> {
            throw new AssertionError("err");
        }));
        show("doPrivileged exception action", () -> AccessController.doPrivileged((PrivilegedExceptionAction<Integer>) () -> 7));
        show("doPrivileged checked", () -> {
            try {
                return AccessController.doPrivileged((PrivilegedExceptionAction<Object>) () -> {
                    throw new IOException("checked inside");
                });
            } catch (PrivilegedActionException e) {
                return "wrapped " + chain(e) + " | exception=" + e.getException();
            }
        });
        show("doPrivileged checked unchecked", () -> AccessController.doPrivileged((PrivilegedExceptionAction<Object>) () -> {
            throw new UnsupportedOperationException("runtime inside");
        }));
        show("doPrivileged null action", () -> AccessController.doPrivileged((PrivilegedAction<Object>) null));
        show("doPrivileged null exception action", () -> AccessController.doPrivileged((PrivilegedExceptionAction<Object>) null));
        show("doPrivileged nested", () -> AccessController.doPrivileged((PrivilegedAction<String>) () ->
                AccessController.doPrivileged((PrivilegedAction<String>) () -> "inner") + "+outer"));
    }
}
