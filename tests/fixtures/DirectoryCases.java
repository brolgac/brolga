import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;

public class DirectoryCases {
    static void show(Exception e) {
        String message = e.getMessage();
        if (e instanceof NullPointerException && message != null && message.startsWith("Cannot ")) {
            System.out.println(e.getClass().getName());
        } else {
            System.out.println(e);
        }
    }

    @SuppressWarnings("try")
    public static void main(String[] args) throws Exception {
        var root = Files.createDirectory(Path.of("folder"));
        var sub = Files.createDirectory(root.resolve("sub"));
        var file = Files.createFile(sub.resolve("file"));
        for (Path p : new Path[]{root,file,Path.of("missing"),null,sub}) {
            try { System.out.println(Files.getFileStore(p).isReadOnly()); } catch(Exception e) { show(e); }
        }
        for (String glob : new String[]{"s*","","[","*","{sub,foo}",null,"s?b"}) {
            try (var stream = Files.newDirectoryStream(root,glob)) {
                var it = stream.iterator();
                try { stream.iterator(); } catch(Exception e) { show(e); }
                System.out.println(it.hasNext());
                stream.close();
                try { System.out.println(it.next()); } catch(Exception e) { show(e); }
                try { stream.iterator(); } catch(Exception e) { show(e); }
            } catch(Exception e) { show(e); }
        }
        try (var stream = Files.newDirectoryStream(root, p -> { throw new IOException("bad"); })) {
            var it = stream.iterator();
            for (int i=0;i<2;i++) {
                try { System.out.println(it.hasNext()); } catch(Exception e) { show(e); }
            }
        }
        var s = (SecureDirectoryStream<Path>)Files.newDirectoryStream(root);
        for (String name : new String[]{"missing","sub","sub/file","sub","sub"}) {
            try { s.deleteDirectory(Path.of(name)); System.out.println("removed"); } catch(Exception e) { show(e); }
            if (name.equals("sub/file")) Files.delete(file);
        }
        s.close();
        try { s.deleteDirectory(Path.of("sub")); } catch(Exception e) { show(e); }
    }
}
