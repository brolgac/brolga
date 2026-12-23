public interface Weighed {
    default int charge() {
        return 1;
    }
}
