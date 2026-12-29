# Jar

This library does not have `java.util.jar`, including `JarFile`.

A JAR file is a ZIP file, so `ZipFile` from `java.util.zip` lists and reads what is in it. Its manifest is the entry `META-INF/MANIFEST.MF`, which is text. Signatures aren't checked that way, and `Multi-Release` versions aren't chosen. Both need a JVM.

```java
static void exampleJar() throws Exception {
    Path jar = Files.createTempFile("example", ".jar");
    try {
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new java.util.zip.ZipEntry("inside.txt"));
            out.write("inside".getBytes());
        }
        try (var zip = new java.util.zip.ZipFile(jar.toFile())) {
            System.out.println(new String(zip.getInputStream(zip.getEntry("inside.txt")).readAllBytes()));
        }
    } finally {
        Files.deleteIfExists(jar);
    }
}
```
