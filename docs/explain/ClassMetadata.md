# ClassMetadata

This library lacks `Class.getInterfaces`, `isRecord`, `isEnum`, `ClassValue`, `Package`, and reflection helpers such as `java.lang.reflect.Array` and `Modifier`.

For a fixed set of known types, use direct class literals and an explicit branch such as `if (type == String.class)`. It cannot discover types or metadata at run time. The remaining queries need a JVM.

```java
static void exampleClassMetadata() throws Exception {
    Class<?> type = String.class;
    if (type == String.class) System.out.println("known");
}
```
