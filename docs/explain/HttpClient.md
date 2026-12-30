# HttpClient

`HttpClient` works for `http` addresses, and on Linux for `https` ones too. `WebSocket` and `HttpClient.Builder.localAddress` do not exist yet.

For `https`, the machine that runs the program needs OpenSSL 3 or 4. See `brolgac --explain TLS`. On macOS, send to a proxy on the loopback address that adds TLS.

```java
static void exampleHttpClient() throws Exception {
    HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:8080/")).build();
    HttpClient client = HttpClient.newHttpClient();
    CompletableFuture<Void> printed = client.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
            .thenAccept(response -> response.body().forEach(System.out::println));
    printed.cancel(true);
}
```
