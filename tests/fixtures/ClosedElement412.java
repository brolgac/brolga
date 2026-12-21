import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

public class ClosedElement412 {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("closed-element-");
        for (int i = 0; i < 3; i++) {
            Files.createFile(dir.resolve("in" + i));
        }
        DirectoryStream<Path> stream = Files.newDirectoryStream(dir);
        Iterator<Path> iterator = stream.iterator();
        iterator.next();
        stream.close();
        System.out.println("without hasNext: " + iterator.hasNext());

        DirectoryStream<Path> queued = Files.newDirectoryStream(dir);
        Iterator<Path> queuedIterator = queued.iterator();
        queuedIterator.hasNext();
        queued.close();
        System.out.println("after hasNext: " + queuedIterator.hasNext() + " "
                + (queuedIterator.next() != null) + " " + queuedIterator.hasNext());

        int[] calls = {0};
        @SuppressWarnings("unchecked")
        DirectoryStream<Path>[] closing = new DirectoryStream[1];
        closing[0] = Files.newDirectoryStream(dir, entry -> {
            calls[0]++;
            closing[0].close();
            return calls[0] == 1;
        });
        Iterator<Path> closingIterator = closing[0].iterator();
        System.out.println("accepting filter that closes: " + closingIterator.hasNext() + " "
                + calls[0] + " " + closingIterator.hasNext());
        System.out.println("accepted entry: "
                + closingIterator.next().getFileName().toString().startsWith("in"));
        System.out.println("after accepted entry: " + closingIterator.hasNext());
        for (int i = 0; i < 3; i++) {
            Files.delete(dir.resolve("in" + i));
        }
        Files.delete(dir);
    }
}
