# Sockets

TCP sockets, name lookup, proxies and `NetworkInterface` work. Channels, such as the one from `Socket.getChannel`, and `SocketImpl` with its factories do not exist yet.

To change what a socket does, subclass `Socket` or `ServerSocket` instead of writing a `SocketImpl`.

```java
static void exampleSockets() throws Exception {
    InetAddress host = InetAddress.ofLiteral("127.0.0.1");
    System.out.println(new InetSocketAddress(host, 8080));
}
```
