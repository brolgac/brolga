public class Upper {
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
        return "Upper's";
    }

    @Override
    public String clone() {
        return "Upper's clone";
    }
}
