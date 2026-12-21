# 0139: The blocking queues are this library's own, and hand each element over in the step that adds it

- Status: adopted
- Date: 2026-12-15

## Decision

`BlockingQueue` is imported from TeaVM. `BlockingDeque`, `ArrayBlockingQueue`, `LinkedBlockingQueue`, `LinkedBlockingDeque` and `SynchronousQueue` are written for this project and share one package-private class, `java.util.concurrent.BlockingElements`. It holds a ring of elements that grows up to the capacity, a number for each element that rises from the first to the last, and two first-come lines of waiting threads.

- A waiting thread is never woken to try again. The thread that adds hands its element to the first waiting taker. The thread that makes room puts in the element of the first waiting adder. Waiters are therefore served in arrival order on every queue, fair or not.
- A served waiter returns what it was served, and an interrupt that arrived before it ran stays set.
- A walk goes by element numbers and ends at the last element there was when it began. `removeIf`, `removeAll` and `retainAll` remove together at the end.
- `drainTo` takes its elements out in one step, lets waiting adders in, and then calls the collection. Nothing is reserved meanwhile, so `remainingCapacity()` is the capacity less `size()` whenever program code runs. What the collection refuses goes to a waiting taker, or back under its own number if there is still room.
- The methods that `AbstractQueue` and `AbstractCollection` document as calling another method of the queue do so (`add` calls `offer`, and so on). No other method calls one a subclass can override.

## Why

Issue 321. TeaVM's `TArrayBlockingQueue` waits through TeaVM's event queue and its thread's interrupt handler, which is host coupling, so nothing of it remains once the wait is replaced. TeaVM's `TLinkedBlockingDeque` is a `LinkedList` with no waiting and no capacity, and TeaVM has no `LinkedBlockingQueue`, `SynchronousQueue` or `BlockingDeque`.

A queue whose woken waiter must find its element still there has to defend against the adding thread's own `poll`, a time limit and an interrupt in between. Handing over leaves none of those cases. Decision 0090's choice 4 does the same for monitors. The API allows a queue that is not fair to serve in any order, so first come is permitted everywhere.

Decision 0138 has no self-calls at all in the concurrent linked classes. Here the four self-calls are the ones the documentation of `AbstractQueue` and `AbstractCollection` states, so they are kept.

## Evidence

- Fixtures `BlockingQueueMethods`, `BlockingQueueCallbacks`, `BlockingQueueThreads` and `BlockingQueueExchange` match OpenJDK 25 in the unoptimized build, the optimized build and the JIT run, each with one output in 100 JVM runs. The thread fixtures gave one output in 20 native runs under gc-stress, optimized and not.
- An outside review with JVM probes (pull request 349) ran interrupt then serve, serve then interrupt, a time limit that passed before service, and both together, on the array and synchronous queues. All gave the JVM's results, and an unserved waiter always left its line.
- The same review found three faults in an earlier `drainTo` that kept the room of an element while the collection's `add` ran: `remainingCapacity` was wrong and both lines could strand, a refused element came back under a new number and an iterator met it twice, and a waiting `putFirst` displaced an element that was there. Each has a case now (`drainTo while add reads the queue`, `drainTo beside an adder and a taker`, and the iterator and `putFirst` cases in `BlockingQueueThreads`).
- A million elements pass between two threads in 0.04 s. Hello and a program of `java.util` queues have the same file size and `.text` as on `main` (1,070,432 and 566,964 bytes; 1,262,992 and 647,780).
- Test fixtures `BlockingQueuesWithoutTasks`, `BlockingQueueOneKind` and `QueuesWithoutBlocking` check that a program without threads links no scheduler and that a program links only the kinds it uses.

## What is given up

- The differences on the status row: 19 callback cases with another outcome than the JVM's, no last-come-first `SynchronousQueue`, an adding thread cannot take its element back from under a waiting taker, served wins over interrupted, and `LinkedBlockingDeque`'s undocumented self-calls.
- A failed `drainTo` can lose elements. When the collection's `add` throws, each element not yet moved goes to a waiting taker or back to its place if there is room. Adders that were waiting on a full queue have taken that room by then, and what does not fit is in neither collection. The API documentation allows this outcome. A `SynchronousQueue.drainTo` whose collection throws loses that element, since its adder has already returned.
- A walk does not see what its own callback adds: `contains(x)` does not find an `x` that the search's `equals` added.
- 8 bytes an element for its number. Numbers are never given again and each end has 2^63 of them.
- The array of a queue does not shrink, and `ArrayBlockingQueue` does not take its whole capacity at once. A removal from the middle moves the fewer of the element's neighbours.
- In a program that can start no thread, an untimed wait ends with the deadlock report and a timed one sleeps for its time.

## What would reopen it

- Real OS threads (the 0.4 and 0.5 milestones): the hand-over relies on a method being whole between its calls into program code.
- A program that loses elements in a failed `drainTo` and needs them kept. Keeping them means holding adders back during the drain, which is what the first version did wrongly.
- A program that relies on a non-fair order or on one of the undocumented self-calls.
- A measured cost of the growing array against nodes, or of an array that stays large.
