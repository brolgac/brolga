# ClassLookup

This compiler does not support `Class.forName` with a name chosen at run time.

For a fixed, known class use a class literal such as `String.class`. A class literal neither looks up an optional class by name nor initializes it as `Class.forName` does. Looking up any name remains undecided; use a JVM when that behavior is required.

```java
static void exampleClassLookup() throws Exception {
    Class<?> type = String.class;
    if (type == String.class) System.out.println("known");
}
```
