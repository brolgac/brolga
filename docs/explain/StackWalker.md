# StackWalker

This library does not have `StackWalker`.

If a snapshot of the current thread’s frames is enough, use `Thread.currentThread().getStackTrace()`. It returns stack-trace elements, not live frame objects, and has different caller-frame positions.

```java
static void exampleStackWalker() throws Exception {
    System.out.println(Thread.currentThread().getStackTrace().length > 0);
}
```
