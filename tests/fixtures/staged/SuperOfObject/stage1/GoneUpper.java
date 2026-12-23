public class GoneUpper {
    @Override
    public int hashCode() {
        return 41;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof String;
    }

    @Override
    public String toString() {
        return "GoneUpper's";
    }

    @Override
    protected Object clone() {
        return "GoneUpper's clone";
    }
}
