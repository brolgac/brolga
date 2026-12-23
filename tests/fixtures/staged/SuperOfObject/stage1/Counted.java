public interface Counted {
    default int count() {
        return 1;
    }
}
