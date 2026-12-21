# ResourceURLs

This library lacks `Class.getResource` and the URL-returning `ClassLoader` resource methods.

If you need only bytes, pass a literal name directly to `getResourceAsStream`, check for null, and close the stream after reading it. The compiler embeds resources it can identify from such calls; a name built at run time may return null if the file was not embedded. `--resources=all` embeds ordinary resource files for dynamic names. A stream cannot supply a URL, enumerate matches, or reopen a resource later by URL.

```java
static void exampleResourceURLs() throws Exception {
    try (InputStream resource = ExplanationReplacements.class.getResourceAsStream("/absent")) {
        System.out.println(resource == null);
    }
}
```
