# 0264: The priority and delay queues share one heap, and a transfer waits for its element's number

- Status: adopted
- Date: 2026-12-29
- Issue: #351

## Decision

`PriorityBlockingQueue` and `DelayQueue` share one heap, `OrderedElements`. `LinkedTransferQueue` uses `BlockingElements`, the class behind the other blocking queues (decision [0139](0139-blocking-queues-hand-each-element-over.md)).

- **Compare first, then move.** The heap finds an element's place, which calls the program's comparison, and only then moves elements, which calls nothing. A comparison that throws, waits or changes the queue loses no element.
- **A transfer waits for a number.** Each element has a number. `transfer` waits until the queue no longer holds the number of its element, whatever took it out: a taker, `remove`, `clear` or an iterator.
- **The line of senders is kept in the order of their numbers.** So a removal at the front readies its sender without looking at the others.
- Threads that wait are served first come, first served, as in 0139.

## Where the outcome differs from the JVM

The documentation leaves each of these open. The test `unbounded_queues_differ_from_openjdk_only_where_listed` holds the full list.

- A comparison that throws leaves the queue as it was.
- `take` of a `DelayQueue` sees an element that `getDelay` adds.
- An element that the collection of a `LinkedTransferQueue`'s `drainTo` refuses stays in the queue, and its sender waits on. If the collection let the sender run before it refused, the sender has returned already.
- A `LinkedTransferQueue`'s spliterator knows its size and splits in half.

## Evidence

All on Linux x86-64, before the merge of #1096.

- **Tests:** the 1,827 differential tests pass, also under GC stress (`JRT_GC_STRESS=1`). The 117 tests of queues and tasks pass with AddressSanitizer.
- **Many senders:** a program takes out the elements of threads that wait in `transfer`, one after the other. The time for all of them, without start-up, on a busy machine and with a JVM that has not warmed up:

| Waiting senders | Here, first run | Here, second run | OpenJDK 25, first run | OpenJDK 25, second run |
| ---: | ---: | ---: | ---: | ---: |
| 4,000 | 0.3 ms | 0.7 ms | 1.6 ms | 6.6 ms |


## What is given up

- A comparison that changes the queue every time it's called makes `add` and `poll` try for ever.
- A removal from the middle of a `LinkedTransferQueue` looks at every waiting sender. So does a sender that comes back behind later ones, after a collection refused its element.

## What would reopen it

- Several threads at the same time (milestone 0.7). The queues rely on a method not being interrupted between its calls into the program.
