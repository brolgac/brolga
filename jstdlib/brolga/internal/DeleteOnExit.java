package brolga.internal;

/** Registers paths for removal after shutdown hooks finish. */
public final class DeleteOnExit {
    private DeleteOnExit() {
    }

    public static void add(String path) {
        NativeFiles.registerDelete(NativeFiles.path(path));
    }
}
