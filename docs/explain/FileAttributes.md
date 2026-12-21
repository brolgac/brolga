# FileAttributes

This library lacks DOS and ACL attribute views and user-principal lookup.

For ordinary Unix permissions, use `Files.getPosixFilePermissions` where it applies. DOS flags and ACL identities have no equivalent here; those need a JVM.

```java
static void exampleFileAttributes() throws Exception {
    Path attrs = Files.createTempFile("attrs", ".txt");
    try { System.out.println(Files.getPosixFilePermissions(attrs) != null); }
    finally { Files.deleteIfExists(attrs); }
}
```
