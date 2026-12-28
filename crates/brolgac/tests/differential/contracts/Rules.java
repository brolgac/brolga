import brolga.contract.NoAllocation;
import java.lang.foreign.*;
import java.lang.invoke.*;

public class Main {
    interface Shape { @NoAllocation int area(); }
    static abstract class Base {
        @NoAllocation abstract void draw();
        @NoAllocation Object held() { return null; }
    }
    static final class Sub extends Base {
        void draw() { sink = new Object(); }
        @Override Object held() { return new Object(); }
    }
    static final class Sq implements Shape { public int area() { return new int[1].length; } }
    interface Unused { @NoAllocation void never(); }

    static Object sink;
    static final Linker LINKER = Linker.nativeLinker();
    static final MethodHandle CALL;
    static final MethodHandle ABS;
    static final Arena ARENA = Arena.global();
    static MemorySegment stub;
    static {
        CALL = LINKER.downcallHandle(FunctionDescriptor.ofVoid());
        ABS = LINKER.downcallHandle(LINKER.defaultLookup().find("abs").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    }

    static void callback() { sink = new Object(); }

    // A helper's use of this class is no first use: the marked method of this class runs.
    static final class Helper { static Object read() { return sink; } }
    @NoAllocation static Object readsBack() { return Helper.read(); }

    @NoAllocation static void callsC() throws Throwable { CALL.invokeExact(stub); }

    public static void main(String[] args) throws Throwable {
        Base b = new Sub();
        b.draw();
        Shape s = new Sq();
        System.out.println(s.area() + " " + (b.held() != null) + (readsBack() != null));
        stub = LINKER.upcallStub(
            MethodHandles.lookup().findStatic(Main.class, "callback", MethodType.methodType(void.class)),
            FunctionDescriptor.ofVoid(), ARENA);
        if (args.length > 0) callsC();
    }
}
