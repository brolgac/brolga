interface Base {
    default String name() {
        return "base";
    }
}

class Face {
    String name() {
        return "face";
    }
}
