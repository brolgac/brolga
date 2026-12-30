# URIAndURL

`URL.openConnection`, `openStream` and `getContent` work for `file` and `http` addresses, and on Linux for `https` ones too. `JarURLConnection`, `ResponseCache` and `URLConnection.getPermission` do not exist.

Use a connection as a `URLConnection`, a `HttpURLConnection` or a `HttpsURLConnection`. For `https`, the machine that runs the program needs OpenSSL 3 or 4. See `brolgac --explain TLS`. On macOS, send to a proxy on the loopback address that adds TLS.

```java
static void exampleURIAndURL() throws Exception {
    java.net.URLConnection connection = java.net.URI.create("http://localhost:8080/").toURL().openConnection();
    connection.setUseCaches(false);
}
```
