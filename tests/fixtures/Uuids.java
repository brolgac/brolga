import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * java.util.UUID: parsing, formatting, fields, ordering and hashing. Random UUIDs print only their
 * shape, version and variant. An implicit NullPointerException prints without its message.
 */
public class Uuids {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static String describe(UUID u) {
        return u + " msb=" + Long.toHexString(u.getMostSignificantBits()) + " lsb=" + Long.toHexString(u.getLeastSignificantBits()) + " v" + u.version()
                + " var" + u.variant() + " hash=" + u.hashCode();
    }

    public static void main(String[] args) {
        String[] inputs = {
            "123e4567-e89b-12d3-a456-426614174000", "123E4567-E89B-12D3-A456-426614174000", "1-2-3-4-5", "0-0-0-0-0",
            "ffffffff-ffff-ffff-ffff-ffffffffffff", "123456789-1-1-1-1", "1-12345-1-1-1", "1-1-12345-1-1", "1-1-1-12345-1",
            "1-1-1-1-1234567890123", "-1-1-1-1", "1--1-1-1", "1-1-1-1-", "1-1-1-1", "1-1-1-1-1-1", "", "x-1-1-1-1", "+1-1-1-1-1",
            "1-+1-1-1-1", " 1-1-1-1-1", "123e4567-e89b-12d3-a456-4266141740001", "123e4567-e89b-12d3-a456-42661417400g",
            "123e4567+e89b-12d3-a456-426614174000", "123e4567-e89b-12d3-a456-42661417400", "00000000000000000000000000000000000000",
            "1-1-1-1-0x1", "123e4567-e89b-12d3-a456-4266141740-0", "123e4567e89b-12d3-a456-4266-14174000", "1-1-1-1-١",
            "0001-1-1-1-1", "fffffffff-1-1-1-1", "+23e4567-e89b-12d3-a456-426614174000", "123e4567-e89b-12d3-a456-42661417400 ",
            "10000000000000000-0-0-0-0", "1-1-1-1-ffffffffffffffff", "g23e4567-e89b-12d3-a456-426614174000",
            "123e4567-e89b-12d3-a456--26614174000", "123e4567-e89b-12d3-a456-+26614174000", "-23e4567-e89b-12d3-a456-426614174000",
            "1-1-1-1--1", "-1-1-1-1-1", "1-1-1-1-1-",
        };
        for (String s : inputs) {
            show("parse [" + s + "]", () -> describe(UUID.fromString(s)));
        }
        show("parse null", () -> UUID.fromString(null));
        show("constructed", () -> describe(new UUID(0x0123456789abcdefL, 0xfedcba9876543210L)));
        show("zero", () -> describe(new UUID(0, 0)));
        show("round trip", () -> {
            UUID u = new UUID(0x8000000000000000L, 0x7fffffffffffffffL);
            return UUID.fromString(u.toString()).equals(u) + " " + u;
        });
        show("compare", () -> {
            UUID x = new UUID(-1L, 1L);
            UUID y = new UUID(1L, 1L);
            UUID z = new UUID(1L, -1L);
            return x.compareTo(y) + " " + y.compareTo(x) + " " + y.compareTo(z) + " " + z.compareTo(y) + " " + y.compareTo(new UUID(1L, 1L));
        });
        show("sorted", () -> {
            TreeSet<UUID> set = new TreeSet<>();
            for (String s : new String[] {"ffffffff-0-0-0-0", "1-0-0-0-0", "80000000-0-0-0-0", "1-0-0-0-1", "1-0-0-8000-0"}) {
                set.add(UUID.fromString(s));
            }
            return set;
        });
        show("compare null", () -> new UUID(0, 0).compareTo(null));
        for (long lsb : new long[] {0L, 0x4000000000000000L, 0x8000000000000000L, 0xA000000000000000L, 0xC000000000000000L, 0xE000000000000000L, -1L}) {
            show("variant " + Long.toHexString(lsb), () -> new UUID(0, lsb).variant());
        }
        show("time based", () -> {
            UUID t = UUID.fromString("c232ab00-9414-11ec-b3c8-9f6bdeced846");
            return t.version() + " " + t.timestamp() + " " + t.clockSequence() + " " + t.node();
        });
        show("time based max", () -> {
            UUID t = new UUID(0xffffffffffff1fffL, -1L);
            return t.version() + " " + t.timestamp() + " " + t.clockSequence() + " " + t.node();
        });
        show("timestamp of v4", () -> UUID.fromString("123e4567-e89b-42d3-a456-426614174000").timestamp());
        show("clockSequence of v4", () -> UUID.fromString("123e4567-e89b-42d3-a456-426614174000").clockSequence());
        show("node of v4", () -> UUID.fromString("123e4567-e89b-42d3-a456-426614174000").node());
        show("timestamp of v1 variant 0", () -> new UUID(0x1000L, 0L).timestamp());
        show("equals", () -> {
            UUID x = new UUID(-1L, 1L);
            return x.equals(new UUID(-1L, 1L)) + " " + x.equals(new UUID(1L, -1L)) + " " + x.equals(null) + " " + x.equals("x") + " " + x.equals(x);
        });
        show("hash set", () -> {
            Set<UUID> set = new HashSet<>();
            set.add(UUID.fromString("1-2-3-4-5"));
            set.add(UUID.fromString("00000001-0002-0003-0004-000000000005"));
            set.add(UUID.fromString("1-2-3-4-6"));
            return set.size() + " " + set.contains(new UUID(0x0000000100020003L, 0x0004000000000005L));
        });
        show("random", () -> {
            List<String> shapes = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (int i = 0; i < 200; i++) {
                UUID u = UUID.randomUUID();
                seen.add(u);
                String s = u.toString();
                if (i < 3) {
                    shapes.add(s.length() + " v" + u.version() + " var" + u.variant() + " " + s.charAt(14) + " " + "89ab".indexOf(s.charAt(19)) / 4
                            + " " + UUID.fromString(s).equals(u) + " " + s.equals(s.toLowerCase()));
                }
            }
            return shapes + " distinct=" + seen.size();
        });
        show("random bits", () -> {
            long msbOr = 0;
            long msbAnd = -1;
            long lsbOr = 0;
            long lsbAnd = -1;
            for (int i = 0; i < 256; i++) {
                UUID u = UUID.randomUUID();
                msbOr |= u.getMostSignificantBits();
                msbAnd &= u.getMostSignificantBits();
                lsbOr |= u.getLeastSignificantBits();
                lsbAnd &= u.getLeastSignificantBits();
            }
            return Long.toHexString(msbOr) + " " + Long.toHexString(msbAnd) + " " + Long.toHexString(lsbOr) + " " + Long.toHexString(lsbAnd);
        });
    }
}
