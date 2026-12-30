import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Reads and writes of a heap buffer's view at types that need a conversion: a result or a value
 * that is an {@code Object}, a box or a wider number. A heap buffer has only the plain
 * {@code get} and {@code set}, and each refuses every other mode, whichever of them a program
 * uses first. Each access runs on a handle in a {@code static final} field and on one that only
 * the run knows.
 */
public class BufferViewConversions {
    private static final VarHandle SHORT =
            MethodHandles.byteBufferViewVarHandle(short[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle CHAR =
            MethodHandles.byteBufferViewVarHandle(char[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle INT =
            MethodHandles.byteBufferViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle LONG =
            MethodHandles.byteBufferViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle FLOAT =
            MethodHandles.byteBufferViewVarHandle(float[].class, ByteOrder.BIG_ENDIAN);
    private static final VarHandle DOUBLE =
            MethodHandles.byteBufferViewVarHandle(double[].class, ByteOrder.BIG_ENDIAN);

    interface Access {
        Object run(ByteBuffer b);
    }

    private static void show(String name, Access access) {
        var b = ByteBuffer.allocate(16);
        for (int i = 0; i < 16; i++) {
            b.put(i, (byte) (i * 5 + 1));
        }
        String result;
        try {
            result = String.valueOf(access.run(b));
        } catch (IllegalStateException e) {
            result = "refused";
        }
        System.out.println(name + " " + result + " " + b.getLong(0));
    }

    private static void shortKnown() {
        show("known short get Object", b -> SHORT.get(b, 0));
        show("known short get Short", b -> (Short) SHORT.get(b, 0));
        show("known short get int", b -> (int) SHORT.get(b, 0));
        show("known short getVolatile Object", b -> SHORT.getVolatile(b, 0));
        show("known short getVolatile Short", b -> (Short) SHORT.getVolatile(b, 0));
        show("known short getVolatile int", b -> (int) SHORT.getVolatile(b, 0));
        show("known short getOpaque Object", b -> SHORT.getOpaque(b, 0));
        show("known short getOpaque Short", b -> (Short) SHORT.getOpaque(b, 0));
        show("known short getOpaque int", b -> (int) SHORT.getOpaque(b, 0));
        show("known short getAcquire Object", b -> SHORT.getAcquire(b, 0));
        show("known short getAcquire Short", b -> (Short) SHORT.getAcquire(b, 0));
        show("known short getAcquire int", b -> (int) SHORT.getAcquire(b, 0));
        show("known short set Object", b -> {
            SHORT.set(b, 0, (Object) (short) 258);
            return "set";
        });
        show("known short set Short", b -> {
            SHORT.set(b, 0, (Short) (short) 258);
            return "set";
        });
        show("known short setVolatile Object", b -> {
            SHORT.setVolatile(b, 0, (Object) (short) 258);
            return "set";
        });
        show("known short setVolatile Short", b -> {
            SHORT.setVolatile(b, 0, (Short) (short) 258);
            return "set";
        });
        show("known short setOpaque Object", b -> {
            SHORT.setOpaque(b, 0, (Object) (short) 258);
            return "set";
        });
        show("known short setOpaque Short", b -> {
            SHORT.setOpaque(b, 0, (Short) (short) 258);
            return "set";
        });
        show("known short setRelease Object", b -> {
            SHORT.setRelease(b, 0, (Object) (short) 258);
            return "set";
        });
        show("known short setRelease Short", b -> {
            SHORT.setRelease(b, 0, (Short) (short) 258);
            return "set";
        });
    }

    private static void shortAny(VarHandle h) {
        show("any short get Object", b -> h.get(b, 0));
        show("any short get Short", b -> (Short) h.get(b, 0));
        show("any short get int", b -> (int) h.get(b, 0));
        show("any short getVolatile Object", b -> h.getVolatile(b, 0));
        show("any short getVolatile Short", b -> (Short) h.getVolatile(b, 0));
        show("any short getVolatile int", b -> (int) h.getVolatile(b, 0));
        show("any short getOpaque Object", b -> h.getOpaque(b, 0));
        show("any short getOpaque Short", b -> (Short) h.getOpaque(b, 0));
        show("any short getOpaque int", b -> (int) h.getOpaque(b, 0));
        show("any short getAcquire Object", b -> h.getAcquire(b, 0));
        show("any short getAcquire Short", b -> (Short) h.getAcquire(b, 0));
        show("any short getAcquire int", b -> (int) h.getAcquire(b, 0));
        show("any short set Object", b -> {
            h.set(b, 0, (Object) (short) 258);
            return "set";
        });
        show("any short set Short", b -> {
            h.set(b, 0, (Short) (short) 258);
            return "set";
        });
        show("any short setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) (short) 258);
            return "set";
        });
        show("any short setVolatile Short", b -> {
            h.setVolatile(b, 0, (Short) (short) 258);
            return "set";
        });
        show("any short setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) (short) 258);
            return "set";
        });
        show("any short setOpaque Short", b -> {
            h.setOpaque(b, 0, (Short) (short) 258);
            return "set";
        });
        show("any short setRelease Object", b -> {
            h.setRelease(b, 0, (Object) (short) 258);
            return "set";
        });
        show("any short setRelease Short", b -> {
            h.setRelease(b, 0, (Short) (short) 258);
            return "set";
        });
    }

    private static void charKnown() {
        show("known char get Object", b -> CHAR.get(b, 0));
        show("known char get Character", b -> (Character) CHAR.get(b, 0));
        show("known char get int", b -> (int) CHAR.get(b, 0));
        show("known char getVolatile Object", b -> CHAR.getVolatile(b, 0));
        show("known char getVolatile Character", b -> (Character) CHAR.getVolatile(b, 0));
        show("known char getVolatile int", b -> (int) CHAR.getVolatile(b, 0));
        show("known char getOpaque Object", b -> CHAR.getOpaque(b, 0));
        show("known char getOpaque Character", b -> (Character) CHAR.getOpaque(b, 0));
        show("known char getOpaque int", b -> (int) CHAR.getOpaque(b, 0));
        show("known char getAcquire Object", b -> CHAR.getAcquire(b, 0));
        show("known char getAcquire Character", b -> (Character) CHAR.getAcquire(b, 0));
        show("known char getAcquire int", b -> (int) CHAR.getAcquire(b, 0));
        show("known char set Object", b -> {
            CHAR.set(b, 0, (Object) '\u0102');
            return "set";
        });
        show("known char set Character", b -> {
            CHAR.set(b, 0, (Character) '\u0102');
            return "set";
        });
        show("known char setVolatile Object", b -> {
            CHAR.setVolatile(b, 0, (Object) '\u0102');
            return "set";
        });
        show("known char setVolatile Character", b -> {
            CHAR.setVolatile(b, 0, (Character) '\u0102');
            return "set";
        });
        show("known char setOpaque Object", b -> {
            CHAR.setOpaque(b, 0, (Object) '\u0102');
            return "set";
        });
        show("known char setOpaque Character", b -> {
            CHAR.setOpaque(b, 0, (Character) '\u0102');
            return "set";
        });
        show("known char setRelease Object", b -> {
            CHAR.setRelease(b, 0, (Object) '\u0102');
            return "set";
        });
        show("known char setRelease Character", b -> {
            CHAR.setRelease(b, 0, (Character) '\u0102');
            return "set";
        });
    }

    private static void charAny(VarHandle h) {
        show("any char get Object", b -> h.get(b, 0));
        show("any char get Character", b -> (Character) h.get(b, 0));
        show("any char get int", b -> (int) h.get(b, 0));
        show("any char getVolatile Object", b -> h.getVolatile(b, 0));
        show("any char getVolatile Character", b -> (Character) h.getVolatile(b, 0));
        show("any char getVolatile int", b -> (int) h.getVolatile(b, 0));
        show("any char getOpaque Object", b -> h.getOpaque(b, 0));
        show("any char getOpaque Character", b -> (Character) h.getOpaque(b, 0));
        show("any char getOpaque int", b -> (int) h.getOpaque(b, 0));
        show("any char getAcquire Object", b -> h.getAcquire(b, 0));
        show("any char getAcquire Character", b -> (Character) h.getAcquire(b, 0));
        show("any char getAcquire int", b -> (int) h.getAcquire(b, 0));
        show("any char set Object", b -> {
            h.set(b, 0, (Object) '\u0102');
            return "set";
        });
        show("any char set Character", b -> {
            h.set(b, 0, (Character) '\u0102');
            return "set";
        });
        show("any char setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) '\u0102');
            return "set";
        });
        show("any char setVolatile Character", b -> {
            h.setVolatile(b, 0, (Character) '\u0102');
            return "set";
        });
        show("any char setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) '\u0102');
            return "set";
        });
        show("any char setOpaque Character", b -> {
            h.setOpaque(b, 0, (Character) '\u0102');
            return "set";
        });
        show("any char setRelease Object", b -> {
            h.setRelease(b, 0, (Object) '\u0102');
            return "set";
        });
        show("any char setRelease Character", b -> {
            h.setRelease(b, 0, (Character) '\u0102');
            return "set";
        });
    }

    private static void intKnown() {
        show("known int get Object", b -> INT.get(b, 0));
        show("known int get Integer", b -> (Integer) INT.get(b, 0));
        show("known int get long", b -> (long) INT.get(b, 0));
        show("known int getVolatile Object", b -> INT.getVolatile(b, 0));
        show("known int getVolatile Integer", b -> (Integer) INT.getVolatile(b, 0));
        show("known int getVolatile long", b -> (long) INT.getVolatile(b, 0));
        show("known int getOpaque Object", b -> INT.getOpaque(b, 0));
        show("known int getOpaque Integer", b -> (Integer) INT.getOpaque(b, 0));
        show("known int getOpaque long", b -> (long) INT.getOpaque(b, 0));
        show("known int getAcquire Object", b -> INT.getAcquire(b, 0));
        show("known int getAcquire Integer", b -> (Integer) INT.getAcquire(b, 0));
        show("known int getAcquire long", b -> (long) INT.getAcquire(b, 0));
        show("known int set Object", b -> {
            INT.set(b, 0, (Object) 16909060);
            return "set";
        });
        show("known int set Integer", b -> {
            INT.set(b, 0, (Integer) 16909060);
            return "set";
        });
        show("known int setVolatile Object", b -> {
            INT.setVolatile(b, 0, (Object) 16909060);
            return "set";
        });
        show("known int setVolatile Integer", b -> {
            INT.setVolatile(b, 0, (Integer) 16909060);
            return "set";
        });
        show("known int setOpaque Object", b -> {
            INT.setOpaque(b, 0, (Object) 16909060);
            return "set";
        });
        show("known int setOpaque Integer", b -> {
            INT.setOpaque(b, 0, (Integer) 16909060);
            return "set";
        });
        show("known int setRelease Object", b -> {
            INT.setRelease(b, 0, (Object) 16909060);
            return "set";
        });
        show("known int setRelease Integer", b -> {
            INT.setRelease(b, 0, (Integer) 16909060);
            return "set";
        });
    }

    private static void intAny(VarHandle h) {
        show("any int get Object", b -> h.get(b, 0));
        show("any int get Integer", b -> (Integer) h.get(b, 0));
        show("any int get long", b -> (long) h.get(b, 0));
        show("any int getVolatile Object", b -> h.getVolatile(b, 0));
        show("any int getVolatile Integer", b -> (Integer) h.getVolatile(b, 0));
        show("any int getVolatile long", b -> (long) h.getVolatile(b, 0));
        show("any int getOpaque Object", b -> h.getOpaque(b, 0));
        show("any int getOpaque Integer", b -> (Integer) h.getOpaque(b, 0));
        show("any int getOpaque long", b -> (long) h.getOpaque(b, 0));
        show("any int getAcquire Object", b -> h.getAcquire(b, 0));
        show("any int getAcquire Integer", b -> (Integer) h.getAcquire(b, 0));
        show("any int getAcquire long", b -> (long) h.getAcquire(b, 0));
        show("any int set Object", b -> {
            h.set(b, 0, (Object) 16909060);
            return "set";
        });
        show("any int set Integer", b -> {
            h.set(b, 0, (Integer) 16909060);
            return "set";
        });
        show("any int setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) 16909060);
            return "set";
        });
        show("any int setVolatile Integer", b -> {
            h.setVolatile(b, 0, (Integer) 16909060);
            return "set";
        });
        show("any int setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) 16909060);
            return "set";
        });
        show("any int setOpaque Integer", b -> {
            h.setOpaque(b, 0, (Integer) 16909060);
            return "set";
        });
        show("any int setRelease Object", b -> {
            h.setRelease(b, 0, (Object) 16909060);
            return "set";
        });
        show("any int setRelease Integer", b -> {
            h.setRelease(b, 0, (Integer) 16909060);
            return "set";
        });
    }

    private static void longKnown() {
        show("known long get Object", b -> LONG.get(b, 0));
        show("known long get Long", b -> (Long) LONG.get(b, 0));
        show("known long get float", b -> (float) LONG.get(b, 0));
        show("known long getVolatile Object", b -> LONG.getVolatile(b, 0));
        show("known long getVolatile Long", b -> (Long) LONG.getVolatile(b, 0));
        show("known long getVolatile float", b -> (float) LONG.getVolatile(b, 0));
        show("known long getOpaque Object", b -> LONG.getOpaque(b, 0));
        show("known long getOpaque Long", b -> (Long) LONG.getOpaque(b, 0));
        show("known long getOpaque float", b -> (float) LONG.getOpaque(b, 0));
        show("known long getAcquire Object", b -> LONG.getAcquire(b, 0));
        show("known long getAcquire Long", b -> (Long) LONG.getAcquire(b, 0));
        show("known long getAcquire float", b -> (float) LONG.getAcquire(b, 0));
        show("known long set Object", b -> {
            LONG.set(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("known long set Long", b -> {
            LONG.set(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("known long setVolatile Object", b -> {
            LONG.setVolatile(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("known long setVolatile Long", b -> {
            LONG.setVolatile(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("known long setOpaque Object", b -> {
            LONG.setOpaque(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("known long setOpaque Long", b -> {
            LONG.setOpaque(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("known long setRelease Object", b -> {
            LONG.setRelease(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("known long setRelease Long", b -> {
            LONG.setRelease(b, 0, (Long) 72623859790382856L);
            return "set";
        });
    }

    private static void longAny(VarHandle h) {
        show("any long get Object", b -> h.get(b, 0));
        show("any long get Long", b -> (Long) h.get(b, 0));
        show("any long get float", b -> (float) h.get(b, 0));
        show("any long getVolatile Object", b -> h.getVolatile(b, 0));
        show("any long getVolatile Long", b -> (Long) h.getVolatile(b, 0));
        show("any long getVolatile float", b -> (float) h.getVolatile(b, 0));
        show("any long getOpaque Object", b -> h.getOpaque(b, 0));
        show("any long getOpaque Long", b -> (Long) h.getOpaque(b, 0));
        show("any long getOpaque float", b -> (float) h.getOpaque(b, 0));
        show("any long getAcquire Object", b -> h.getAcquire(b, 0));
        show("any long getAcquire Long", b -> (Long) h.getAcquire(b, 0));
        show("any long getAcquire float", b -> (float) h.getAcquire(b, 0));
        show("any long set Object", b -> {
            h.set(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("any long set Long", b -> {
            h.set(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("any long setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("any long setVolatile Long", b -> {
            h.setVolatile(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("any long setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("any long setOpaque Long", b -> {
            h.setOpaque(b, 0, (Long) 72623859790382856L);
            return "set";
        });
        show("any long setRelease Object", b -> {
            h.setRelease(b, 0, (Object) 72623859790382856L);
            return "set";
        });
        show("any long setRelease Long", b -> {
            h.setRelease(b, 0, (Long) 72623859790382856L);
            return "set";
        });
    }

    private static void floatKnown() {
        show("known float get Object", b -> FLOAT.get(b, 0));
        show("known float get Float", b -> (Float) FLOAT.get(b, 0));
        show("known float get double", b -> (double) FLOAT.get(b, 0));
        show("known float getVolatile Object", b -> FLOAT.getVolatile(b, 0));
        show("known float getVolatile Float", b -> (Float) FLOAT.getVolatile(b, 0));
        show("known float getVolatile double", b -> (double) FLOAT.getVolatile(b, 0));
        show("known float getOpaque Object", b -> FLOAT.getOpaque(b, 0));
        show("known float getOpaque Float", b -> (Float) FLOAT.getOpaque(b, 0));
        show("known float getOpaque double", b -> (double) FLOAT.getOpaque(b, 0));
        show("known float getAcquire Object", b -> FLOAT.getAcquire(b, 0));
        show("known float getAcquire Float", b -> (Float) FLOAT.getAcquire(b, 0));
        show("known float getAcquire double", b -> (double) FLOAT.getAcquire(b, 0));
        show("known float set Object", b -> {
            FLOAT.set(b, 0, (Object) 2.5f);
            return "set";
        });
        show("known float set Float", b -> {
            FLOAT.set(b, 0, (Float) 2.5f);
            return "set";
        });
        show("known float setVolatile Object", b -> {
            FLOAT.setVolatile(b, 0, (Object) 2.5f);
            return "set";
        });
        show("known float setVolatile Float", b -> {
            FLOAT.setVolatile(b, 0, (Float) 2.5f);
            return "set";
        });
        show("known float setOpaque Object", b -> {
            FLOAT.setOpaque(b, 0, (Object) 2.5f);
            return "set";
        });
        show("known float setOpaque Float", b -> {
            FLOAT.setOpaque(b, 0, (Float) 2.5f);
            return "set";
        });
        show("known float setRelease Object", b -> {
            FLOAT.setRelease(b, 0, (Object) 2.5f);
            return "set";
        });
        show("known float setRelease Float", b -> {
            FLOAT.setRelease(b, 0, (Float) 2.5f);
            return "set";
        });
    }

    private static void floatAny(VarHandle h) {
        show("any float get Object", b -> h.get(b, 0));
        show("any float get Float", b -> (Float) h.get(b, 0));
        show("any float get double", b -> (double) h.get(b, 0));
        show("any float getVolatile Object", b -> h.getVolatile(b, 0));
        show("any float getVolatile Float", b -> (Float) h.getVolatile(b, 0));
        show("any float getVolatile double", b -> (double) h.getVolatile(b, 0));
        show("any float getOpaque Object", b -> h.getOpaque(b, 0));
        show("any float getOpaque Float", b -> (Float) h.getOpaque(b, 0));
        show("any float getOpaque double", b -> (double) h.getOpaque(b, 0));
        show("any float getAcquire Object", b -> h.getAcquire(b, 0));
        show("any float getAcquire Float", b -> (Float) h.getAcquire(b, 0));
        show("any float getAcquire double", b -> (double) h.getAcquire(b, 0));
        show("any float set Object", b -> {
            h.set(b, 0, (Object) 2.5f);
            return "set";
        });
        show("any float set Float", b -> {
            h.set(b, 0, (Float) 2.5f);
            return "set";
        });
        show("any float setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) 2.5f);
            return "set";
        });
        show("any float setVolatile Float", b -> {
            h.setVolatile(b, 0, (Float) 2.5f);
            return "set";
        });
        show("any float setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) 2.5f);
            return "set";
        });
        show("any float setOpaque Float", b -> {
            h.setOpaque(b, 0, (Float) 2.5f);
            return "set";
        });
        show("any float setRelease Object", b -> {
            h.setRelease(b, 0, (Object) 2.5f);
            return "set";
        });
        show("any float setRelease Float", b -> {
            h.setRelease(b, 0, (Float) 2.5f);
            return "set";
        });
    }

    private static void doubleKnown() {
        show("known double get Object", b -> DOUBLE.get(b, 0));
        show("known double get Double", b -> (Double) DOUBLE.get(b, 0));
        show("known double getVolatile Object", b -> DOUBLE.getVolatile(b, 0));
        show("known double getVolatile Double", b -> (Double) DOUBLE.getVolatile(b, 0));
        show("known double getOpaque Object", b -> DOUBLE.getOpaque(b, 0));
        show("known double getOpaque Double", b -> (Double) DOUBLE.getOpaque(b, 0));
        show("known double getAcquire Object", b -> DOUBLE.getAcquire(b, 0));
        show("known double getAcquire Double", b -> (Double) DOUBLE.getAcquire(b, 0));
        show("known double set Object", b -> {
            DOUBLE.set(b, 0, (Object) (-1.25));
            return "set";
        });
        show("known double set Double", b -> {
            DOUBLE.set(b, 0, (Double) (-1.25));
            return "set";
        });
        show("known double setVolatile Object", b -> {
            DOUBLE.setVolatile(b, 0, (Object) (-1.25));
            return "set";
        });
        show("known double setVolatile Double", b -> {
            DOUBLE.setVolatile(b, 0, (Double) (-1.25));
            return "set";
        });
        show("known double setOpaque Object", b -> {
            DOUBLE.setOpaque(b, 0, (Object) (-1.25));
            return "set";
        });
        show("known double setOpaque Double", b -> {
            DOUBLE.setOpaque(b, 0, (Double) (-1.25));
            return "set";
        });
        show("known double setRelease Object", b -> {
            DOUBLE.setRelease(b, 0, (Object) (-1.25));
            return "set";
        });
        show("known double setRelease Double", b -> {
            DOUBLE.setRelease(b, 0, (Double) (-1.25));
            return "set";
        });
    }

    private static void doubleAny(VarHandle h) {
        show("any double get Object", b -> h.get(b, 0));
        show("any double get Double", b -> (Double) h.get(b, 0));
        show("any double getVolatile Object", b -> h.getVolatile(b, 0));
        show("any double getVolatile Double", b -> (Double) h.getVolatile(b, 0));
        show("any double getOpaque Object", b -> h.getOpaque(b, 0));
        show("any double getOpaque Double", b -> (Double) h.getOpaque(b, 0));
        show("any double getAcquire Object", b -> h.getAcquire(b, 0));
        show("any double getAcquire Double", b -> (Double) h.getAcquire(b, 0));
        show("any double set Object", b -> {
            h.set(b, 0, (Object) (-1.25));
            return "set";
        });
        show("any double set Double", b -> {
            h.set(b, 0, (Double) (-1.25));
            return "set";
        });
        show("any double setVolatile Object", b -> {
            h.setVolatile(b, 0, (Object) (-1.25));
            return "set";
        });
        show("any double setVolatile Double", b -> {
            h.setVolatile(b, 0, (Double) (-1.25));
            return "set";
        });
        show("any double setOpaque Object", b -> {
            h.setOpaque(b, 0, (Object) (-1.25));
            return "set";
        });
        show("any double setOpaque Double", b -> {
            h.setOpaque(b, 0, (Double) (-1.25));
            return "set";
        });
        show("any double setRelease Object", b -> {
            h.setRelease(b, 0, (Object) (-1.25));
            return "set";
        });
        show("any double setRelease Double", b -> {
            h.setRelease(b, 0, (Double) (-1.25));
            return "set";
        });
    }

    /** A mode that no plain access shares comes first here, with a type that only it uses at first. */
    private static void orderedFirst() {
        show("ordered first", b -> (Number) INT.getVolatile(b, 0));
        show("plain second", b -> (Number) INT.get(b, 0));
    }

    public static void main(String[] args) {
        orderedFirst();
        shortKnown();
        shortAny(args.length == 0 ? SHORT : null);
        charKnown();
        charAny(args.length == 0 ? CHAR : null);
        intKnown();
        intAny(args.length == 0 ? INT : null);
        longKnown();
        longAny(args.length == 0 ? LONG : null);
        floatKnown();
        floatAny(args.length == 0 ? FLOAT : null);
        doubleKnown();
        doubleAny(args.length == 0 ? DOUBLE : null);
    }
}
