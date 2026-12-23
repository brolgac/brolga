public class Failure extends Exception {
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
        return "Failure's";
    }

    @Override
    protected Object clone() {
        return "Failure's clone";
    }
}
