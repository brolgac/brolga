# NioChannels

The program uses a part of `java.nio.channels` that isn't supported yet, such as direct buffers, file channels, pipes, datagrams, or a channel opened for IPv4 or IPv6 by name. TCP channels and selectors work, with these limits:

- **Opening.** Use `SocketChannel.open()` followed by `connect`, or `ServerSocketChannel.open()` followed by `bind`.
- **Buffers.** Use `ByteBuffer.allocate` and not `allocateDirect`.
- **Selectors.** They are supported on Linux.

A cancelled key keeps its channel registered until the selector's next selection, as the documentation of `SelectableChannel` says. Until then `configureBlocking(true)` throws an `IllegalBlockingModeException`. Call `selectNow()` first.

A buffer from `ByteBuffer.allocate` works with every channel here. It can't be passed to C code.

```java
static void exampleNioChannels() throws Exception {
    ByteBuffer buffer = ByteBuffer.allocate(4);
    buffer.putInt(7);
    System.out.println(buffer.getInt(0));
}
```
