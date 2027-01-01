# HttpServer

The HTTP server of `com.sun.net.httpserver` works, but `SimpleFileServer` does not exist yet. An `HttpsServer` builds and refuses every client, as a JVM's does with the default context, because a program cannot give it a key.

To serve HTTPS, run an `HttpServer` on the loopback address and end TLS in a proxy in front of it. To serve files, write an `HttpHandler` that reads them with `java.nio.file.Files`, and refuse a path that leaves the folder.

```java
static void exampleHttpServer() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.stop(0);
}
```
