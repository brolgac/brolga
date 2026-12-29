# Zip

This library reads and writes ZIP and GZIP files with `java.util.zip`. Two parts of the package are missing:

- **`ZipError`.** It is obsolete and going to be removed from Java. Catch `ZipException` instead.
- **The `ByteBuffer` methods of `Inflater`.** Use the ones that take a `byte[]`.

`java.util.jar` is a package of its own and is missing. `ZipFile` and `ZipInputStream` read a JAR file as the ZIP file that it is.
