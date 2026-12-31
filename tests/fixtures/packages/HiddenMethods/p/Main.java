package p;

import q.Other;

/**
 * Asks one object for two methods of one name, in both orders. The class that a call names decides
 * which of the two runs.
 */
public class Main {
    static Other escaped;

    static int baseFirst(Other o) { return ((Base) o).first() * 100 + o.first(); }
    static int otherFirst(Other o) { return o.second() * 100 + ((Base) o).second(); }
    static int overridden(Other o) { return ((Base) o).open() * 100 + o.open(); }

    static int general(Base b) { return b.third(); }
    static int copied(Other o, int n) {
        int sum = 0;
        for (int i = 0; i < n; i++) sum += general(o) * 1000 + o.third();
        return sum;
    }

    static String attempt(Other o) {
        try {
            return "" + baseFirst(o) + otherFirst(o);
        } catch (NullPointerException e) {
            return "null";
        }
    }

    public static void main(String[] args) {
        Other other = new Other();
        System.out.println(baseFirst(other) + " " + otherFirst(other) + " " + overridden(other) + " " + copied(other, 3));
        System.out.println(attempt(null) + " " + attempt(other));
        escaped = new Other();
        System.out.println(baseFirst(escaped) + " " + otherFirst(escaped) + " " + copied(escaped, 2));
    }
}
