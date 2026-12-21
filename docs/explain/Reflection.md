# Reflection

This compiler does not support run-time lookup of methods, fields, constructors or annotations.

Call a known member directly, such as `text.length()`. For a choice among known members, write a `switch` or generate direct calls before the build. A dynamic name that can select any member cannot be handled this way.

```java
static void exampleReflection() throws Exception {
    String text = "abc"; System.out.println(text.length());
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0154-reflective-member-access-is-not-planned.md
