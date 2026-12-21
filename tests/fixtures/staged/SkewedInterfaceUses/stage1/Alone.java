public interface Alone {
    String must();

    default String may() {
        return "alone";
    }
}
