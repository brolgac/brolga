package brolga.internal;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/** What the engine uses of the library's class of this name, whose loads only the compiler can make. */
public final class ByteViews {
    private static final VarHandle INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle LONG = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    private ByteViews() {
    }

    public static int getIntLittle(byte[] bytes, int index) {
        return (int) INT.get(bytes, index);
    }

    public static void setIntLittle(byte[] bytes, int index, int value) {
        INT.set(bytes, index, value);
    }

    public static long getLongLittle(byte[] bytes, int index) {
        return (long) LONG.get(bytes, index);
    }

    public static void setLongLittle(byte[] bytes, int index, long value) {
        LONG.set(bytes, index, value);
    }
}
