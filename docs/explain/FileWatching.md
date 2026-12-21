# FileWatching

This library does not have `WatchService` and related watch types.

If occasional changes suffice, poll `Files.getLastModifiedTime(path)` for a known path. Polling can miss short-lived changes and does not report the same event stream.

```java
static void exampleFileWatching() throws Exception {
    Path watched = Files.createTempFile("watch", ".txt");
    try { System.out.println(Files.getLastModifiedTime(watched).toMillis() > 0); }
    finally { Files.deleteIfExists(watched); }
}
```
