// Class names and component types: getName, getSimpleName, getCanonicalName, getComponentType and isArray
// for top-level, member, local and anonymous classes, enum constants with bodies, arrays of each
// and primitive types, and getClass called through an interface-typed receiver.
import java.util.ArrayList;
import java.util.List;

public class ClassNames {
    static class Member {
        class Inner {}
    }

    interface Shape {
        String name();
    }

    enum Op {
        PLUS,
        MINUS {
            @Override
            public String toString() {
                return "minus";
            }
        }
    }

    static String describe(Class<?> c) {
        Class<?> component = c.getComponentType();
        return c.getName() + " | " + c.getSimpleName() + " | " + c.getCanonicalName() + " | "
                + (component == null ? "no component" : "component " + component.getName())
                + " | primitive=" + c.isPrimitive() + " | array=" + c.isArray();
    }

    public static void main(String[] args) {
        class Local implements Shape {
            public String name() {
                return "local";
            }
        }
        Shape anonymous = new Shape() {
            public String name() {
                return "anonymous";
            }
        };
        Class<?>[] classes = {
            ClassNames.class, Member.class, Member.Inner.class, Shape.class, Op.class,
            Op.MINUS.getClass(), Local.class, anonymous.getClass(), String.class, ArrayList.class,
            int[].class, long[][].class, boolean[].class, double[].class, char[].class,
            String[].class, Member.Inner[][].class, Local[].class,
            Shape[].class, Op[].class, int.class, void.class
        };
        for (Class<?> c : classes) {
            System.out.println(describe(c));
        }

        Shape local = new Local();
        System.out.println("through interface: " + local.getClass().getSimpleName() + " "
                + anonymous.getClass().getName() + " " + local.name() + " " + anonymous.name());
        CharSequence text = "abc";
        System.out.println("CharSequence: " + text.getClass().getName());
        List<String> list = new ArrayList<>();
        System.out.println("List: " + list.getClass().getName() + " " + list.getClass().getCanonicalName());
        Comparable<Integer> boxed = 7;
        System.out.println("Comparable: " + boxed.getClass().getSimpleName());
        Runnable runnable = new Runnable() {
            public void run() {}
        };
        System.out.println("Runnable: " + runnable.getClass().getName() + " ["
                + runnable.getClass().getSimpleName() + "] " + runnable.getClass().getCanonicalName());
        Object[] nested = new int[2][3];
        System.out.println("nested: " + nested.getClass().getComponentType().getComponentType()
                + " " + nested[0].getClass().getComponentType());
        System.out.println("same class: " + (int[].class.getComponentType() == int.class) + " "
                + (String[][].class.getComponentType() == String[].class));
    }
}
