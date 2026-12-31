package q;

/** Declares methods with the names of {@link p.Base}'s, of which only {@code open} overrides one. */
public class Other extends p.Base {
    public int first() { return 21; }
    public int second() { return 22; }
    public int third() { return 23; }
    @Override public int open() { return 24; }
}
