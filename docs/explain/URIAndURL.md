# URIAndURL

This library does not have `java.net`, including `URI` and `URL`.

For a local file path, use `Path.of("data.bin")` for a known local file only when the input is already a path, not a URI string. URI parsing and network access need a JVM.

```java
static void exampleURIAndURL() throws Exception {
    System.out.println(Path.of("data.bin").getFileName());
}
```
