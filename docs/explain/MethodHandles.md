# MethodHandles

This library has method handles of methods, from `Lookup.findStatic` and `findVirtual`, and of C functions, from `Linker.downcallHandle`. They are called with `invokeExact` and can be bound with `bindTo`. It has no `invoke`, no conversions of a handle, no handles of constructors or fields, and no `VarHandle`.

When the target is known, call its method directly, such as `text.length()`, or access its field.

```java
static void exampleMethodHandles() throws Exception {
    String text = "abc"; System.out.println(text.length());
}
```
