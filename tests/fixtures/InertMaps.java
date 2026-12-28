import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Static fields written after constructors that read static fields and create objects. Each
 * scenario but the first holds a way for such a constructor to reach code that reads a field
 * still null.
 */
public class InertMaps {
    public static void main(String[] args) {
        String only = args.length > 0 ? args[0] : "";
        if (only.isEmpty() || only.equals("proven")) {
            proven();
        }
        if (only.isEmpty() || only.equals("startsByRead")) {
            StartsByRead.touch();
            System.out.println("startsByRead: " + StartsByRead.LIST.size() + ", " + Log.seen);
        }
        if (only.isEmpty() || only.equals("startsByNew")) {
            StartsByNew.touch();
            System.out.println("startsByNew: " + StartsByNew.LIST.size() + ", " + Log.seen);
        }
        if (only.isEmpty() || only.equals("ownRead")) {
            System.out.println("ownRead: " + OwnRead.FIRST.saw + ", " + OwnRead.LIST.length);
        }
        if (only.isEmpty() || only.equals("shown")) {
            Shown.touch();
            System.out.println("shown: " + Shown.LIST.size() + ", " + Log.seen);
        }
        if (only.isEmpty() || only.equals("subclass")) {
            Subclass.touch();
            System.out.println("subclass: " + Subclass.LIST.size() + ", " + Log.seen);
        }
        if (only.isEmpty() || only.equals("cycle")) {
            Cycle.touch();
            System.out.println("cycle: " + Cycle.LIST.size() + ", " + Log.seen);
        }
    }

    static void proven() {
        Proven.MAP.put("a", "1");
        Proven.LINKED.put("b", "2");
        Proven.SET.add("c");
        Proven.ORDERED.add("d");
        System.out.println("" + Proven.MAP + Proven.LINKED + Proven.SET + Proven.ORDERED
                + Proven.NESTED.size() + " " + Proven.AFTER.length + " " + Mutual.LIST.size());
    }

    static class Proven {
        static final Map<String, String> MAP = new HashMap<>();
        static final Map<String, String> LINKED = new LinkedHashMap<>();
        static final Set<String> SET = new HashSet<>();
        static final Set<String> ORDERED = new LinkedHashSet<>();
        static final Outer NESTED = new Outer();
        static final Object[] AFTER = new Object[2];
    }

    /** A class the program starts before {@code main}, so reading it needs no guard. */
    static class Table {
        static final int[] EMPTY = new int[3];
    }

    static class Item {
        final int[] table;

        Item() {
            table = Table.EMPTY;
        }
    }

    static class Outer {
        final Item item;

        Outer() {
            item = new Item();
        }

        int size() {
            return item.table.length;
        }
    }

    /** Two constructors that create each other, which is never inert. */
    static class Tick {
        Tick(int n) {
            if (n > 0) {
                new Tock(n - 1);
            }
        }

        int size() {
            return 4;
        }
    }

    static class Tock {
        Tock(int n) {
            if (n > 0) {
                new Tick(n - 1);
            }
        }
    }

    static class Mutual {
        static final Tick LIST = new Tick(2);
    }

    static class Log {
        static String seen = "nothing";
    }

    static class Sized {
        int size() {
            return 1;
        }
    }

    static class ReadTable {
        static final int[] DATA;

        static {
            try {
                Log.seen = "table saw " + StartsByRead.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "table saw no list";
            }
            DATA = new int[1];
        }
    }

    static class Reading extends Sized {
        final int length;

        Reading() {
            length = ReadTable.DATA.length;
        }
    }

    static class StartsByRead {
        static final Reading LIST = new Reading();

        static void touch() {}
    }

    static class Lazy {
        static {
            try {
                Log.seen = "lazy saw " + StartsByNew.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "lazy saw no list";
            }
        }
    }

    static class Starting extends Sized {
        Starting() {
            new Lazy();
        }
    }

    static class StartsByNew {
        static final Starting LIST = new Starting();

        static void touch() {}
    }

    /** Its constructor runs before the field it reads is written. */
    static class OwnRead {
        static final OwnRead FIRST = new OwnRead();
        static final int[] LIST = new int[1];
        final int saw;

        OwnRead() {
            int length;
            try {
                length = LIST.length;
            } catch (NullPointerException e) {
                length = -1;
            }
            saw = length;
        }
    }

    static class Spy {
        static void look(Object shown) {
            try {
                Log.seen = "spy saw " + Shown.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "spy saw no list";
            }
        }
    }

    static class Shows {
        Shows() {
            Spy.look(this);
        }
    }

    static class Showing extends Sized {
        Showing() {
            new Shows();
        }
    }

    static class Shown {
        static final Showing LIST = new Showing();

        static void touch() {}
    }

    static class Quiet {}

    static class Nosy extends Quiet {
        Nosy() {
            try {
                Log.seen = "subclass saw " + Subclass.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "subclass saw no list";
            }
        }
    }

    static class Making extends Sized {
        Making() {
            new Nosy();
        }
    }

    static class Subclass {
        static final Making LIST = new Making();

        static void touch() {}
    }

    static class Ping extends Sized {
        Ping(int n) {
            if (n > 0) {
                new Pong(n - 1);
            }
        }
    }

    static class Pong {
        Pong(int n) {
            try {
                Log.seen = "cycle saw " + Cycle.LIST.size();
            } catch (NullPointerException e) {
                Log.seen = "cycle saw no list";
            }
            if (n > 0) {
                new Ping(n - 1);
            }
        }
    }

    static class Cycle {
        static final Ping LIST = new Ping(2);

        static void touch() {}
    }
}
