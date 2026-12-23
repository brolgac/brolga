public class One {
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
        return "One's";
    }

    @Override
    protected Object clone() {
        return "One's clone";
    }
}
