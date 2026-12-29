public class LoopTypeGuards {
    static class Parent { final int[] base = new int[7]; }
    static final class Child extends Parent { final int[] extra = new int[3]; }
    static Parent choose(int n) { return n == 0 ? new Parent() : new Child(); }
    static int sample(Parent parent, int rounds) {
        int sum = parent.base.length;
        for (int i = 0; i < rounds; i++) {
            if (parent instanceof Child child) {
                sum += child.extra.length;
            }
        }
        return sum;
    }
    static int explicit(Parent parent, int rounds) {
        int sum = parent.base.length;
        for (int i = 0; i < rounds; i++) {
            if (parent instanceof Child) {
                sum += ((Child) parent).extra.length;
            }
        }
        return sum;
    }
    static int arrays(Object value, int rounds) {
        value.getClass();
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            if (value instanceof int[] values) {
                sum += values.length;
            }
        }
        return sum;
    }
    static int nested(Parent parent, int outer, int inner) {
        int sum = parent.base.length;
        for (int i = 0; i < outer; i++) {
            if (parent instanceof Child child) {
                for (int j = 0; j < inner; j++) {
                    sum += child.extra.length;
                }
            }
        }
        return sum;
    }
    public static void main(String[] args) {
        Parent parent = choose(args.length);
        System.out.println(sample(parent, 0));
        System.out.println(sample(parent, 3));
        System.out.println(sample(new Child(), 0));
        System.out.println(sample(new Child(), 3));
        System.out.println(explicit(parent, 0));
        System.out.println(explicit(parent, 3));
        System.out.println(explicit(new Child(), 3));
        System.out.println(arrays(new Object(), 0));
        System.out.println(arrays(new Object(), 3));
        System.out.println(arrays(new int[5], 0));
        System.out.println(arrays(new int[5], 3));
        System.out.println(nested(parent, 0, 2));
        System.out.println(nested(parent, 2, 0));
        System.out.println(nested(parent, 2, 2));
        System.out.println(nested(new Child(), 2, 2));
    }
}
