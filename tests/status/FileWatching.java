import java.nio.file.FileSystems;

/** Missing: file watching ({@code WatchService}, {@code WatchKey}, {@code Path.register}). */
public class FileWatching {
    public static void main(String[] args) throws Exception {
        FileSystems.getDefault().newWatchService().close();
    }
}
