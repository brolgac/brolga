# JavaSerialization

This compiler does not support `ObjectInputStream` or `ObjectOutputStream` serialization.

For a format you control, write explicit fields through `DataOutputStream` and read them with `DataInputStream`. This is a different format and cannot read existing Java-serialized objects.

```java
static void exampleJavaSerialization() throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream output = new DataOutputStream(bytes); output.writeInt(42); output.close();
    DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
    System.out.println(input.readInt()); input.close();
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
