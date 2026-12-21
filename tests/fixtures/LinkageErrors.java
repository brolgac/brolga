/**
 * Constructors, messages, causes, initCause rules and subtype relations for the five linkage and
 * class-file error classes.
 */
public class LinkageErrors {
    static void check(String label, Throwable t) {
        System.out.println(label
                + " class=" + t.getClass().getName()
                + " super=" + t.getClass().getSuperclass().getName()
                + " linkage=" + (t instanceof LinkageError)
                + " format=" + (t instanceof ClassFormatError)
                + " error=" + (t instanceof Error)
                + " msg=" + t.getMessage()
                + " cause=" + t.getCause());
    }

    static void checkInitCause(String label, Throwable t, Throwable c) {
        try {
            t.initCause(c);
            System.out.println(label + " -> OK cause=" + t.getCause());
        } catch (IllegalStateException e) {
            System.out.println(label + " -> ISE: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Throwable cause = new IllegalStateException("boom");
        Throwable nullCause = null;
        String nullMsg = null;

        check("BME()", new BootstrapMethodError());
        check("BME(msg)", new BootstrapMethodError("bad site"));
        check("BME(null String)", new BootstrapMethodError(nullMsg));
        check("BME(msg, cause)", new BootstrapMethodError("bad site", cause));
        check("BME(msg, null)", new BootstrapMethodError("bad site", nullCause));
        check("BME(null, null)", new BootstrapMethodError(nullMsg, nullCause));
        check("BME(cause)", new BootstrapMethodError(cause));
        check("BME(null Throwable)", new BootstrapMethodError(nullCause));

        check("CCE()", new ClassCircularityError());
        check("CCE(msg)", new ClassCircularityError("cycle"));
        check("CCE(null)", new ClassCircularityError(nullMsg));

        check("CFE()", new ClassFormatError());
        check("CFE(msg)", new ClassFormatError("bad magic"));
        check("CFE(null)", new ClassFormatError(nullMsg));

        check("UCVE()", new UnsupportedClassVersionError());
        check("UCVE(msg)", new UnsupportedClassVersionError("version 99"));
        check("UCVE(null)", new UnsupportedClassVersionError(nullMsg));

        check("VE()", new VerifyError());
        check("VE(msg)", new VerifyError("stack mismatch"));
        check("VE(null)", new VerifyError(nullMsg));

        Throwable next = new IllegalArgumentException("next");
        checkInitCause("BME().initCause", new BootstrapMethodError(), next);
        checkInitCause("BME(null Throwable).initCause", new BootstrapMethodError(nullCause), next);
        checkInitCause("BME(cause).initCause", new BootstrapMethodError(cause), next);
        checkInitCause("BME(null, null).initCause", new BootstrapMethodError(nullMsg, nullCause), next);
        checkInitCause("BME(msg).initCause", new BootstrapMethodError("m"), next);
        checkInitCause("CCE().initCause", new ClassCircularityError(), next);
        checkInitCause("CFE().initCause", new ClassFormatError(), next);
        checkInitCause("UCVE().initCause", new UnsupportedClassVersionError(), next);
        checkInitCause("VE().initCause", new VerifyError(), next);

        try {
            throw new UnsupportedClassVersionError("70.0");
        } catch (ClassFormatError e) {
            System.out.println("caught as CFE: " + e.getMessage());
        }
        try {
            throw new BootstrapMethodError("bsm");
        } catch (LinkageError e) {
            System.out.println("caught as LE: " + e.getMessage());
        }
    }
}
