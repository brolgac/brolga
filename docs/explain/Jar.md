# Jar

This library does not have `java.util.jar`, including `JarFile`.

If the program only needs known files from a JAR, extract them before building and read UTF-8 text with `Files.readString(path)`, or arbitrary bytes with `Files.readAllBytes(path)`. They can also be embedded as resources. Manifest and archive inspection still need a JVM.

```java
static void exampleJar() throws Exception {
    Path extracted = Files.createTempFile("extracted", ".txt");
    try { Files.writeString(extracted, "inside"); System.out.println(Files.readString(extracted)); System.out.println(Files.readAllBytes(extracted).length); }
    finally { Files.deleteIfExists(extracted); }
}
```
