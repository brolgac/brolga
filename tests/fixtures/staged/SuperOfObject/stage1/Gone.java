public class Gone {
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
        return "Gone's";
    }

    @Override
    protected Object clone() {
        return "Gone's clone";
    }
}
