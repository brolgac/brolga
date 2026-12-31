# Sockets

TCP sockets, name lookup, proxies and `NetworkInterface` work. `getChannel()` returns the channel that created a socket, or null for ordinary sockets. `SocketImpl` and its factories are unavailable.

To change what a socket does, subclass `Socket` or `ServerSocket` instead of writing a `SocketImpl`.

```java
static void exampleSockets() throws Exception {
    InetAddress host = InetAddress.ofLiteral("127.0.0.1");
    System.out.println(new InetSocketAddress(host, 8080));
}
```
