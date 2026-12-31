package p;

/** Its package-private methods can't be overridden from another package. */
public class Base {
    int first() { return 11; }
    int second() { return 12; }
    int third() { return 13; }
    protected int open() { return 14; }
}
