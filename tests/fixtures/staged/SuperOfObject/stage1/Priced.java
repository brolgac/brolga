public interface Priced {
    default int charge() {
        return 2;
    }
}
