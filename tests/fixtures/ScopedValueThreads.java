import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** A binding belongs to the thread that made it: no other thread sees or disturbs it. */
public class ScopedValueThreads {
    static final ScopedValue<String> KEY = ScopedValue.newInstance();

    static String describe() {
        return KEY.isBound() ? "bound to " + KEY.get() : "unbound";
    }

    static void show(String label) {
        System.out.println(label + ": " + describe());
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static void inherited() throws Exception {
        Thread platform = new Thread(() -> show("platform thread"));
        platform.start();
        platform.join();
        Thread.ofVirtual().start(() -> show("virtual thread")).join();
        Thread local = new Thread(() -> show("thread made inside, run directly"));
        local.run();
        try (var pool = Executors.newFixedThreadPool(1)) {
            pool.submit(() -> show("fixed pool")).get();
        }
        try (var single = Executors.newSingleThreadExecutor()) {
            single.submit(() -> show("single thread")).get();
        }
        try (var each = Executors.newVirtualThreadPerTaskExecutor()) {
            each.submit(() -> show("virtual per task")).get();
        }
        CompletableFuture.runAsync(() -> show("common pool")).get();
        CompletableFuture.supplyAsync(ScopedValueThreads::describe)
                .thenAccept(seen -> System.out.println("supplied: " + seen))
                .get();
        ((Executor) Runnable::run).execute(() -> show("direct executor"));
    }

    /** Two threads inside {@code run} of one carrier at once, each rebinding in turn. */
    static void shared() throws Exception {
        var carrier = ScopedValue.where(KEY, "shared");
        CountDownLatch bothIn = new CountDownLatch(2);
        CountDownLatch firstRebound = new CountDownLatch(1);
        CountDownLatch secondLooked = new CountDownLatch(1);
        CountDownLatch firstLeft = new CountDownLatch(1);
        String[] seen = new String[6];
        Thread first = new Thread(() -> {
            carrier.run(() -> {
                bothIn.countDown();
                await(bothIn);
                ScopedValue.where(KEY, "first's own").run(() -> {
                    firstRebound.countDown();
                    await(secondLooked);
                    seen[0] = describe();
                });
                seen[1] = describe();
            });
            seen[2] = describe();
            firstLeft.countDown();
        });
        Thread second = new Thread(() -> {
            carrier.run(() -> {
                bothIn.countDown();
                await(firstRebound);
                seen[3] = describe();
                secondLooked.countDown();
                await(firstLeft);
                seen[4] = describe();
            });
            seen[5] = describe();
        });
        first.start();
        second.start();
        first.join();
        second.join();
        for (String line : seen) {
            System.out.println(line);
        }
    }

    /** A thread that a failed task leaves behind holds no binding for the next task. */
    static void reused() throws Exception {
        try (var single = Executors.newSingleThreadExecutor()) {
            var failed = single.submit(() -> ScopedValue.where(KEY, "leaking").run(() -> {
                throw new IllegalStateException(KEY.get());
            }));
            try {
                failed.get();
            } catch (Exception e) {
                System.out.println("task failed with " + e.getCause().getMessage());
            }
            single.submit(() -> show("next task")).get();
        }
    }

    /** Many short-lived threads beside a few that stay bound while the others come and go. */
    static void many() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch staying = new CountDownLatch(5);
        int[] wrong = new int[1];
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String value = "stays " + i;
            threads.add(Thread.ofVirtual().start(() -> ScopedValue.where(KEY, value).run(() -> {
                staying.countDown();
                await(release);
                if (!value.equals(KEY.get())) {
                    wrong[0]++;
                }
            })));
        }
        await(staying);
        for (int i = 0; i < 500; i++) {
            String value = "comes " + i;
            Thread passing = Thread.ofVirtual().start(() -> {
                if (KEY.isBound()) {
                    wrong[0]++;
                }
                ScopedValue.where(KEY, value).run(() -> {
                    Thread.yield();
                    if (!value.equals(KEY.get())) {
                        wrong[0]++;
                    }
                });
                if (KEY.isBound()) {
                    wrong[0]++;
                }
            });
            if (i % 3 == 0) {
                passing.join();
            } else {
                threads.add(passing);
            }
        }
        release.countDown();
        for (Thread thread : threads) {
            thread.join();
        }
        System.out.println("wrong " + wrong[0]);
    }

    public static void main(String[] args) throws Exception {
        ScopedValue.where(KEY, "main's").run(() -> {
            try {
                inherited();
                shared();
                reused();
                many();
                show("main afterwards");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        show("main left");
    }
}
