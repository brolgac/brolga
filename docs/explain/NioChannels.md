# NioChannels

This library lacks channel I/O and direct buffers; it has `ClosedChannelException`.

For ordinary in-memory bytes use `ByteBuffer.allocate(4)` instead of `allocateDirect`. A heap buffer has different storage and cannot substitute for channel or native I/O.

```java
static void exampleNioChannels() throws Exception {
    ByteBuffer buffer = ByteBuffer.allocate(4);
    buffer.putInt(7);
    System.out.println(buffer.getInt(0));
}
```
