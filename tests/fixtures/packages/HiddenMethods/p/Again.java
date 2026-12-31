package p;

/** Back in the first package, where a method overrides both of its name. */
public class Again extends q.Other {
    @Override public int first() { return 31; }
    @Override public int third() { return 33; }
}
