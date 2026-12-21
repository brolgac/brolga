package java.lang;

import java.util.Objects;
import brolga.internal.Throwables;

/**
 * One frame of a stack trace. Written from the API documentation of
 * {@code java.lang.StackTraceElement}.
 */
public final class StackTraceElement implements java.io.Serializable {
    private static final long serialVersionUID = 6992337162326171013L;

    private final String classLoaderName;
    private final String moduleName;
    private final String moduleVersion;
    private final String declaringClass;
    private final String methodName;
    private final String fileName;
    private final int lineNumber;

    /** The runtime made this element, so its class loader is a built-in one and not shown. */
    private final transient boolean fromRuntime;

    public StackTraceElement(String declaringClass, String methodName, String fileName,
            int lineNumber) {
        this(null, null, null, declaringClass, methodName, fileName, lineNumber);
    }

    public StackTraceElement(String classLoaderName, String moduleName, String moduleVersion,
            String declaringClass, String methodName, String fileName, int lineNumber) {
        this(classLoaderName, moduleName, moduleVersion, declaringClass, methodName, fileName,
                lineNumber, false);
    }

    private StackTraceElement(String classLoaderName, String moduleName, String moduleVersion,
            String declaringClass, String methodName, String fileName, int lineNumber,
            boolean fromRuntime) {
        this.classLoaderName = classLoaderName;
        this.moduleName = moduleName;
        this.moduleVersion = moduleVersion;
        this.declaringClass = Objects.requireNonNull(declaringClass, "Declaring class is null");
        this.methodName = Objects.requireNonNull(methodName, "Method name is null");
        this.fileName = fileName;
        this.lineNumber = lineNumber;
        this.fromRuntime = fromRuntime;
    }

    /**
     * A frame of a trace the runtime captured. A standard library class is in the
     * {@code java.base} module; a program class is in the unnamed module of the application
     * class loader.
     */
    public static StackTraceElement __jrtFrame(String declaringClass, String methodName,
            String fileName, int lineNumber, boolean library) {
        return new StackTraceElement(library ? null : "app", library ? "java.base" : null, null,
                declaringClass, methodName, fileName, lineNumber, true);
    }

    public String getFileName() {
        return fileName;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public String getModuleName() {
        return moduleName;
    }

    public String getModuleVersion() {
        return moduleVersion;
    }

    public String getClassLoaderName() {
        return classLoaderName;
    }

    public String getClassName() {
        return declaringClass;
    }

    public String getMethodName() {
        return methodName;
    }

    public boolean isNativeMethod() {
        return lineNumber == -2;
    }

    @Override
    public String toString() {
        StringBuilder s = new StringBuilder();
        boolean loaderShown = !fromRuntime && classLoaderName != null && !classLoaderName.isEmpty();
        if (loaderShown) {
            s.append(classLoaderName).append('/');
        }
        if (moduleName != null && !moduleName.isEmpty()) {
            s.append(moduleName);
            if (moduleVersion != null && !moduleVersion.isEmpty()) {
                s.append('@').append(moduleVersion);
            }
            s.append('/');
        } else if (loaderShown) {
            s.append('/');
        }
        s.append(declaringClass).append('.').append(methodName).append('(');
        if (isNativeMethod()) {
            s.append("Native Method");
        } else if (fileName == null) {
            s.append("Unknown Source");
        } else {
            s.append(fileName);
            if (lineNumber >= 0) {
                s.append(':').append(Throwables.decimal(lineNumber));
            }
        }
        return s.append(')').toString();
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj instanceof Throwables.Frame f) {
            return Throwables.sameAsFrame(this, f);
        }
        return obj instanceof StackTraceElement e
                && lineNumber == e.lineNumber
                && declaringClass.equals(e.declaringClass)
                && methodName.equals(e.methodName)
                && Objects.equals(fileName, e.fileName)
                && Objects.equals(classLoaderName, e.classLoaderName)
                && Objects.equals(moduleName, e.moduleName)
                && Objects.equals(moduleVersion, e.moduleVersion);
    }

    @Override
    public int hashCode() {
        return Objects.hash(classLoaderName, moduleName, moduleVersion, declaringClass,
                methodName, fileName, lineNumber);
    }
}
