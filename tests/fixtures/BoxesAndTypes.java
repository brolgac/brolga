import java.util.ArrayList;
import java.util.List;

/** Box caches, equality, comparison and the primitive Class objects behind TYPE. */
public class BoxesAndTypes {
    interface Body {
        Object run() throws Throwable;
    }

    static void t(String n, Body r) {
        try {
            System.out.println(n + " = " + r.run());
        } catch (NullPointerException e) {
            System.out.println(n + " -> NullPointerException");
        } catch (Throwable e) {
            System.out.println(n + " -> " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    static String describe(Class<?> c) {
        return c.getName() + "|" + c.getSimpleName() + "|" + c + "|" + c.isPrimitive() + "|" + c.isInstance(1)
                + "|" + (c.getSuperclass() == null ? "none" : c.getSuperclass().getName());
    }

    public static void main(String[] args) {
        Class<?>[] types = {Boolean.TYPE, Byte.TYPE, Character.TYPE, Short.TYPE, Integer.TYPE, Long.TYPE, Float.TYPE,
            Double.TYPE, Void.TYPE, int.class, void.class, Integer.class, String.class, int[].class, Runnable.class};
        for (Class<?> c : types) {
            System.out.println("class " + describe(c));
        }
        t("identity", () -> (Integer.TYPE == int.class) + " " + (int.class == Integer.TYPE) + " " + ((Class<?>) long.class == int.class)
                + " " + (Integer.TYPE.equals(int.class)) + " " + (Integer.TYPE.hashCode() == int.class.hashCode())
                + " " + ((Class<?>) int.class == Integer.class) + " " + int.class.isInstance(5) + " " + Integer.class.isInstance(5));
        t("cast", () -> int.class.cast(null));
        t("cast boxed", () -> int.class.cast(5));
        List<Class<?>> fields = new ArrayList<>();
        fields.add(char.class);
        fields.add(double.class);
        t("list", () -> fields + " " + fields.contains(Character.TYPE));

        t("Integer cache", () -> (Integer.valueOf(127) == Integer.valueOf(127)) + " " + (Integer.valueOf(-128) == Integer.valueOf(-128))
                + " " + (Integer.valueOf(128) == Integer.valueOf(128)) + " " + (Integer.valueOf(-129) == Integer.valueOf(-129)));
        t("Long cache", () -> (Long.valueOf(127) == Long.valueOf(127)) + " " + (Long.valueOf(-128) == Long.valueOf(-128))
                + " " + (Long.valueOf(128) == Long.valueOf(128)));
        t("Short/Byte cache", () -> (Short.valueOf((short) 100) == Short.valueOf((short) 100)) + " "
                + (Byte.valueOf((byte) -128) == Byte.valueOf((byte) -128)) + " "
                + (Character.valueOf('\u007f') == Character.valueOf('\u007f')) + " "
                + (Boolean.valueOf("TRUE") == Boolean.TRUE));
        t("autobox", () -> {
            Integer a = 100;
            Integer b = 100;
            Long c = 5L;
            Character d = 'x';
            return (a == b) + " " + c.equals(5L) + " " + c.equals(5) + " " + d.equals('x') + " " + a.compareTo(b);
        });
        t("equals", () -> Integer.valueOf(1).equals(1) + " " + Integer.valueOf(1).equals(1L) + " " + Long.valueOf(1).equals(1)
                + " " + Double.valueOf(0.0).equals(-0.0) + " " + Double.valueOf(Double.NaN).equals(Double.NaN)
                + " " + Float.valueOf(0f).equals(-0f) + " " + Boolean.TRUE.equals(true) + " " + Short.valueOf((short) 1).equals(1));
        t("hashCode", () -> Integer.valueOf(-7).hashCode() + " " + Long.valueOf(-7).hashCode() + " " + Long.hashCode(1L << 32)
                + " " + Double.valueOf(1.5).hashCode() + " " + Float.valueOf(1.5f).hashCode() + " " + Boolean.hashCode(true)
                + " " + Boolean.FALSE.hashCode() + " " + Character.hashCode('a') + " " + Short.hashCode((short) -2)
                + " " + Byte.hashCode((byte) -2));
        t("compare", () -> Integer.compare(3, 5) + " " + Long.compare(5, 3) + " " + Boolean.compare(false, true) + " "
                + Character.compare('b', 'a') + " " + Short.compare((short) 3, (short) 9) + " " + Byte.compare((byte) 9, (byte) -9)
                + " " + Double.compare(-0.0, 0.0) + " " + Float.compare(Float.NaN, 1f) + " " + Boolean.TRUE.compareTo(false)
                + " " + Integer.valueOf(4).compareTo(9) + " " + Double.valueOf(1).compareTo(Double.NaN));
        t("toString", () -> Integer.valueOf(-5) + " " + Long.valueOf(Long.MIN_VALUE) + " " + Short.toString((short) -1) + " "
                + Byte.toString((byte) 127) + " " + Boolean.toString(false) + " " + Character.toString(65) + " "
                + Character.toString('z') + " " + Double.valueOf(1e100) + " " + Float.valueOf(-1e-10f));
        t("Number views", () -> {
            List<Number> nums = List.of(300, 5000000000L, (short) -300, (byte) -3, 3.99, -2.5f);
            StringBuilder out = new StringBuilder();
            for (Number n : nums) {
                out.append(n.byteValue()).append(',').append(n.shortValue()).append(',').append(n.intValue()).append(',')
                        .append(n.longValue()).append(',').append(n.floatValue()).append(',').append(n.doubleValue()).append(' ');
            }
            return out;
        });
        t("Boolean", () -> Boolean.parseBoolean("tRuE") + " " + Boolean.parseBoolean("yes") + " " + Boolean.parseBoolean(null)
                + " " + Boolean.valueOf((String) null) + " " + Boolean.logicalAnd(true, false) + " " + Boolean.logicalOr(true, false)
                + " " + Boolean.logicalXor(true, true) + " " + Boolean.getBoolean("no.such.property") + " "
                + Boolean.getBoolean("") + " " + Boolean.getBoolean(null));
        t("getInteger", () -> Integer.getInteger("no.such.property") + " " + Integer.getInteger("no.such.property", 7) + " "
                + Long.getLong("no.such.property", 8L) + " " + Long.getLong("") + " " + Integer.getInteger(null, 3));
        t("Integer(String)", () -> new Integer("12") + new Long("-3") + new Short("4") + new Byte("5"));
        t("Character box", () -> Character.valueOf('q').charValue() + " " + Character.valueOf('q').compareTo('a') + " "
                + Character.getNumericValue('Ⅻ') + " " + Character.isLetter('ß'));
        t("unboxing null", () -> {
            Integer n = null;
            return n + 1;
        });
    }
}
