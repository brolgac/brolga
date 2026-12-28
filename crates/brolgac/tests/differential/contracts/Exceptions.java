import brolga.contract.NoAllocation;

public class Main {
    static Object sink;
    static int count;
    static double divisor;
    static Object nothing;
    static Object[] strings = new String[1];
    static RuntimeException problem = new RuntimeException();
    static AssertionError error = new AssertionError();
    static FailedSelf escaped;

    static class First {
        static int value = fail();
    }
    static class Parent { static int value = fail(); }
    static class Child extends Parent { static int own = 1; }
    interface Broken {
        int VALUE = fail();
        default void method() {}
    }
    static class Implementor implements Broken { static int value = 1; }
    static class FailedSelf {
        static int value;
        int instance;
        static { escaped = new FailedSelf(); if (count == 0) throw problem; }
        @NoAllocation void ownGuardAllocates() {
            try { count = value; } catch (NoClassDefFoundError e) { count++; }
        }
    }
    static class ErrorInit {
        static int value;
        static { if (count == 0) throw error; }
    }
    static int fail() { throw problem; }
    static void nullThrow() { throw (RuntimeException) nothing; }
    static void recurse() { recurse(); }

    @NoAllocation static void callerCatchesAllocates() {
        try { nullThrow(); } catch (NullPointerException e) { count++; }
    }
    @NoAllocation static void stringIndexAllocates() {
        try { count = "".charAt(-1); } catch (IndexOutOfBoundsException e) { count++; }
    }
    @NoAllocation static void remainderAllocates() {
        try { count = (int)(1L % count); } catch (ArithmeticException e) { count++; }
    }
    @NoAllocation static void floatingDivisionHolds() {
        try { count = (int)(1.0 / divisor); } catch (ArithmeticException e) { count++; }
    }
    @NoAllocation static void parseErrorAllocates() {
        try { count = (int)Double.parseDouble("x"); } catch (NumberFormatException e) { count++; }
    }
    @NoAllocation static void arrayStoreAllocates() {
        try { strings[0] = problem; } catch (ArrayStoreException e) { count++; }
    }
    @NoAllocation static void negativeArrayAllocates() {
        try { sink = new int[-1]; } catch (NegativeArraySizeException e) { count++; }
    }
    @NoAllocation static void negativeMultiArrayAllocates() {
        try { sink = new int[1][-1]; } catch (NegativeArraySizeException e) { count++; }
    }
    @NoAllocation static void monitorStateAllocates() {
        try { strings.notify(); } catch (IllegalMonitorStateException e) { count++; }
    }
    @NoAllocation static void waitingMonitorAllocates() throws InterruptedException {
        try { strings.wait(1); } catch (IllegalMonitorStateException e) { count++; }
    }
    @NoAllocation static void nullFieldAllocates() {
        try { count = ((FailedSelf) nothing).instance; }
        catch (NullPointerException e) { count++; }
    }
    @NoAllocation static void firstFailureAllocates() {
        try { count = First.value; } catch (ExceptionInInitializerError e) { count++; }
    }
    @NoAllocation static void superclassFailureAllocates() {
        try { count = Child.own; } catch (ExceptionInInitializerError e) { count++; }
    }
    @NoAllocation static void superinterfaceFailureAllocates() {
        try { count = Implementor.value; } catch (ExceptionInInitializerError e) { count++; }
    }
    @NoAllocation static void interfaceFailureAllocates() {
        try { count = Broken.VALUE; } catch (ExceptionInInitializerError e) { count++; }
    }
    @NoAllocation static void errorFailureAllocates() {
        try { count = ErrorInit.value; } catch (AssertionError e) { count++; }
    }
    @NoAllocation static void laterSuperclassFailureAllocates() {
        try { count = Child.own; } catch (NoClassDefFoundError e) { count++; }
    }
    @NoAllocation static void vmHandlerAllocates() {
        try { recurse(); } catch (StackOverflowError e) { sink = new Object(); }
    }
    @NoAllocation static void vmBroadHolds() {
        try { recurse(); } catch (Throwable e) { count++; }
    }
    @NoAllocation static void oversizedArrayAllocates() {
        try { sink = new int[Integer.MAX_VALUE]; } catch (OutOfMemoryError e) { count++; }
    }
    @NoAllocation static void userVmErrorAllocates() {
        try { throw new OutOfMemoryError(); } catch (VirtualMachineError e) { count++; }
    }
    @NoAllocation static void throwableTextAllocates() { sink = problem.toString(); }
    @NoAllocation static void suppressedAllocates() { sink = problem.getSuppressed(); }
    @NoAllocation static void addSuppressedAllocates() { problem.addSuppressed(error); }
    @NoAllocation static void causeCheckAllocates() {
        try { problem.initCause(problem); } catch (IllegalArgumentException e) { count++; }
    }
    @NoAllocation static void getterHolds() { sink = problem.getMessage(); }
    // What the runtime makes for a call that reaches it through a table.
    static int unit(CharSequence s) { return s.charAt(9); }
    @NoAllocation static void sequenceIndexAllocates() {
        try { count = unit("abc"); } catch (StringIndexOutOfBoundsException e) { count++; }
    }
    static Cloneable array = new int[1];
    @NoAllocation static void arrayTextAllocates() { sink = array.toString(); }
    // The error of a full heap does not count. What the program made before it, or makes in its
    // handler, does, on a path that nothing else leaves by a caught exception.
    static void fill() {
        sink = new int[4];
        sink = new long[Integer.MAX_VALUE];
        throw new IllegalStateException();
    }
    @NoAllocation static void beforeMemoryErrorAllocates() {
        try {
            sink = new int[4];
            sink = new long[Integer.MAX_VALUE];
            throw new IllegalStateException();
        } catch (OutOfMemoryError e) { count++; }
    }
    @NoAllocation static void belowMemoryErrorAllocates() {
        try { fill(); } catch (OutOfMemoryError e) { count++; }
    }
    @NoAllocation static void memoryHandlerAllocates() {
        try {
            sink = new long[Integer.MAX_VALUE];
            throw new IllegalStateException();
        } catch (OutOfMemoryError e) { sink = new Object(); }
    }
    @NoAllocation static void libraryConstructorHolds() {
        try { if (count > 99) throw new java.net.ConnectException("at " + count); }
        catch (NullPointerException | java.io.IOException e) { throw problem; }
    }
    // A handler that throws another exception than it caught hands the first on under the
    // second's class: what was made on the way to the first counts where the second is caught.
    static int[] two = new int[2];
    static final IllegalStateException kept = new IllegalStateException();
    static int element(int i) { return two[i]; }
    static int translatedHere(int i) {
        try { return two[i]; } catch (ArrayIndexOutOfBoundsException e) { throw kept; }
    }
    static int translatedAbove(int i) {
        try { return element(i); } catch (ArrayIndexOutOfBoundsException e) { throw kept; }
    }
    static void makesAndThrows() throws java.io.IOException {
        if (count >= 0) { sink = new Object(); throw new java.io.IOException(); }
    }
    static void translatedOwn() {
        try { makesAndThrows(); } catch (java.io.IOException e) { throw kept; }
    }
    static int translatedToNew(int i) {
        try { return two[i]; }
        catch (ArrayIndexOutOfBoundsException e) { throw new IllegalStateException(); }
    }
    @NoAllocation static void translatedHereAllocates() {
        try { count = translatedHere(5); } catch (IllegalStateException e) { count++; }
    }
    @NoAllocation static void translatedAboveAllocates() {
        try { count = translatedAbove(5); } catch (IllegalStateException e) { count++; }
    }
    @NoAllocation static void translatedOwnAllocates() {
        try { translatedOwn(); } catch (IllegalStateException e) { count++; }
    }
    @NoAllocation static void translatedElsewhereHolds() {
        try { count = translatedToNew(1); } catch (UnsupportedOperationException e) { count++; }
    }
    public static void main(String[] args) throws InterruptedException {
        if (args[0].equals("own")) {
            try { count = FailedSelf.value; } catch (ExceptionInInitializerError e) {}
            escaped.ownGuardAllocates();
            System.out.println(count);
            return;
        }
        if (args[0].equals("later")) {
            try { count = Child.own; } catch (ExceptionInInitializerError e) {}
        }
        switch (args[0]) {
            case "caller" -> callerCatchesAllocates();
            case "store" -> arrayStoreAllocates();
            case "stringIndex" -> stringIndexAllocates();
            case "remainder" -> remainderAllocates();
            case "floating" -> floatingDivisionHolds();
            case "parse" -> parseErrorAllocates();
            case "negative" -> negativeArrayAllocates();
            case "multi" -> negativeMultiArrayAllocates();
            case "monitor" -> monitorStateAllocates();
            case "wait" -> waitingMonitorAllocates();
            case "first" -> firstFailureAllocates();
            case "parent" -> superclassFailureAllocates();
            case "default" -> superinterfaceFailureAllocates();
            case "interface" -> interfaceFailureAllocates();
            case "error" -> errorFailureAllocates();
            case "later" -> laterSuperclassFailureAllocates();
            case "vmHandler" -> vmHandlerAllocates();
            case "vmBroad" -> vmBroadHolds();
            case "oom" -> oversizedArrayAllocates();
            case "userVm" -> userVmErrorAllocates();
            case "text" -> throwableTextAllocates();
            case "getSuppressed" -> suppressedAllocates();
            case "addSuppressed" -> addSuppressedAllocates();
            case "cause" -> causeCheckAllocates();
            case "getter" -> getterHolds();
            case "field" -> nullFieldAllocates();
            case "sequence" -> sequenceIndexAllocates();
            case "arrayText" -> { arrayTextAllocates(); count = ((String) sink).startsWith("[I@") ? 1 : 0; }
            case "beforeMemory" -> beforeMemoryErrorAllocates();
            case "belowMemory" -> belowMemoryErrorAllocates();
            case "memoryHandler" -> memoryHandlerAllocates();
            case "library" -> libraryConstructorHolds();
            case "translatedHere" -> translatedHereAllocates();
            case "translatedAbove" -> translatedAboveAllocates();
            case "translatedOwn" -> translatedOwnAllocates();
            case "translatedElsewhere" -> translatedElsewhereHolds();
        }
        System.out.println(count);
    }
}
