# MethodHandles

This library does not have `MethodHandles` or `VarHandle`.

When the target is known, call its method directly, such as `text.length()`, or access its field. A name selected at run time cannot be substituted this way and needs a JVM until the planned lookup support arrives.

```java
static void exampleMethodHandles() throws Exception {
    String text = "abc"; System.out.println(text.length());
}
```
