# ResourceURLs

`Class.getResource` and the `ClassLoader` resource lookups give a `resource:` address for a file the compiler embedded. A folder's name and a class file outside `META-INF` find nothing, and the address is no file: `Path.of` and `new File` refuse it, as they refuse the address of an entry of a jar.

Name each file you need with a string constant passed straight to the lookup, check for null, and read it with `openStream`. A name built at run time may return null if the file was not embedded; `--resources=all` embeds ordinary resource files for dynamic names. In place of listing a folder, put the names in a resource file of their own and look that up.

```java
static void exampleResourceURLs() throws Exception {
    try (InputStream resource = ExplanationReplacements.class.getResourceAsStream("/absent")) {
        System.out.println(resource == null);
    }
}
```
