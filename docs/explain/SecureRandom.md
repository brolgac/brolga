# SecureRandom

This library does not have `SecureRandom`.

On Linux-like systems, read random bytes from the system device:


Use this only when the system device is trusted and initialized; Linux can return `/dev/urandom` bytes before its entropy pool is initialized during early boot. The code requires the full key length before use. This ties the program to Linux-like systems. `Random` is not cryptographically secure. Use a JVM when you need `SecureRandom` or provider behavior.

```java
static void exampleSecureRandom() throws Exception {
    try (InputStream in = Files.newInputStream(Path.of("/dev/urandom"))) {
        byte[] key = in.readNBytes(16);
        if (key.length != 16) throw new EOFException("short random read");
        System.out.println(key.length);
    }
}
```
