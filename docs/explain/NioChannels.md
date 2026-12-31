# NioChannels

Use `SocketChannel.open()` followed by `connect` for blocking TCP, or `ServerSocketChannel.open()` followed by `bind` and `accept` for a listener. The built-in provider supports heap buffers and socket views. Selector registration, non-blocking mode, explicit protocol families and file channels are unavailable.

For ordinary in-memory bytes use `ByteBuffer.allocate(4)` instead of `allocateDirect`. A heap buffer works with blocking socket channels. It cannot provide a native address.

```java
static void exampleNioChannels() throws Exception {
    ByteBuffer buffer = ByteBuffer.allocate(4);
    buffer.putInt(7);
    System.out.println(buffer.getInt(0));
}
```
