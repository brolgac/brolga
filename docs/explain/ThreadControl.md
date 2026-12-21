# ThreadControl

This library does not have `Thread.stop`, `suspend` or `resume`.

For cooperative cancellation, call `interrupt()` and have the worker check `isInterrupted()` or handle `InterruptedException`. For pausing, use a `Condition`; this requires the worker to cooperate and does not freeze it at an arbitrary instruction.

```java
static void exampleThreadControl() throws Exception {
    Thread worker = new Thread(() -> { while (!Thread.currentThread().isInterrupted()) Thread.yield(); });
    worker.start(); worker.interrupt(); worker.join(); System.out.println("stopped");
    ReentrantLock pauseLock = new ReentrantLock();
    Condition resumed = pauseLock.newCondition();
    AtomicBoolean paused = new AtomicBoolean(true);
    Thread pauser = new Thread(() -> {
        pauseLock.lock();
        try {
            while (paused.get()) resumed.await();
            System.out.println("resumed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            pauseLock.unlock();
        }
    });
    pauser.start();
    pauseLock.lock();
    try { paused.set(false); resumed.signalAll(); } finally { pauseLock.unlock(); }
    pauser.join();
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
