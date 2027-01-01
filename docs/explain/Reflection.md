# Reflection

A `Class` can read its runtime annotations. Use `getAnnotation` to read one, `getAnnotationsByType` to include repeated annotations, or `getAnnotations` to list them. The `getDeclared…` forms omit inherited annotations.

The compiler does not support finding methods, fields or constructors at run time, or reading annotations from those members or their parameters.

Call a known member directly, such as `text.length()`. For a choice among known members, write a `switch` or generate direct calls before the build. A dynamic name that can select any member cannot be handled this way.

Two libraries replace common uses of reflection with code that an annotation processor writes when `javac` runs:

- **JSON:** avaje-jsonb
- **Dependency injection:** avaje-inject. Its aspects do not work here, because they look up methods by name.

```java
static void exampleReflection() throws Exception {
    String text = "abc"; System.out.println(text.length());
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0154-reflective-member-access-is-not-planned.md
