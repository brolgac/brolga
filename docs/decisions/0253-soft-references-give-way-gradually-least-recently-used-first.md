# 0253: Soft references give way gradually, least recently used first

- Status: adopted
- Date: 2026-12-28
- Issue: #1014, extends 0185, 0234 and 0257

## Decision

brolgac supports `SoftReference`. The class is written for this project, next to the other reference classes, because TeaVM's version never lets go of its value and ignores queues.

- **What only soft references keep may fill half of the room that the rest of the program leaves under the maximum heap.** With a maximum of 1 GB and 600 MB of other data, caches keep up to 200 MB. Every collection applies this, so a cache shrinks as the program grows. Nearly every program has a maximum (0257).
- **The least recently used go first.** A reference counts as used when it is made and when `get()` reads it. The collector starts with the references that were used last and keeps their data until the room is full. Data that two references share counts once. When the data of one reference is too large for the room that is left, the collector skips it, and an older reference with less data can still stay.
- **One collection can't take minutes.** To see whether the data of a reference fits, the collector has to follow it. When thousands of references lead to the same data and it is too large, the collector would follow it thousands of times in vain. So it counts the bytes it followed in vain. Once they are more than everything it keeps, it clears the remaining references without looking at them.
- **Without memory for its own list,** the collector can't follow the data of a reference, and clears that reference.
- **References that wait for a queue:** when only a soft reference keeps a `ReferenceQueue`, the cleared references that wait for that queue stay with it and don't count against the room. What they hold softly themselves goes.
- **When an allocation is refused, the share shrinks in steps:** a quarter, an eighth and a sixteenth of the room, and then nothing. After each step the allocation is tried again, and the first success ends it. So everything is cleared only right before an `OutOfMemoryError`, which the documentation demands.
- **An `OutOfMemoryError` for another reason,** such as an array longer than the limit, clears all soft references first too. When the program or the library throws one with `throw`, nothing is cleared, because the documentation speaks only of the virtual machine.
- **When the system can't say how much memory it has,** there is no maximum. Then soft references stay until an allocation is refused.

The collector doesn't measure time. It counts collections, so all uses between the same two collections are equal, and so is everything older than 15 collections. No option changes any of this.

## Evidence

A cache of 128 entries takes 98,304 requests, of which seven in eight go to a quarter of the entries. Requests arrive steadily and wait for the one before them. A hit costs 1 unit of time, a miss 2,000 and a collection 100. "Everything at once" is the usual simple rule: nothing is cleared until an allocation is refused, and then all of it. With that rule, the server is busy half of the time.

| Load | Rule | Misses | Most in any 100 requests | p99 | p99.9 |
| --- | --- | ---: | ---: | ---: | ---: |
| memory use stays level, the cache fits | everything at once | 15,629 | 41 | 43,044 | 45,043 |
| | half, in steps | 0 | 0 | 1 | 101 |
| memory use grows towards the maximum | everything at once | 7,588 | 41 | 1,009,763 | 1,074,492 |
| | half, in steps | 6,008 | 30 | 52,732 | 61,172 |

This is a model. No remote service was measured.

| Tried | Result |
| --- | --- |
| a quarter of the room instead of half | 7,862 misses with growing memory, more than when everything goes at once, so dropped |
| three quarters of the room instead of half | fewer misses, but not chosen, for the reason below |
| a list sorted by last use | not built, because 16 groups by age need no extra memory and no sorting |

**Why half and not more.** Six loads with growing memory were run with both shares. They differ in how much garbage each request makes, and in whether an entry is one block or 5,000 small objects.

| Three quarters compared with half | |
| --- | --- |
| misses | 14% to 27% fewer, in all six loads |
| instructions, with entries of small objects | 13% fewer with 16 KB of garbage for each request, 26% more with 64 KB |
| most misses in any 100 requests, with entries of small objects | 37 instead of 30 with 16 KB, 37 in both with 64 KB |

So a server that has its machine to itself would gain from a larger share. But the maximum heap of a program without a setting is three quarters of the machine's memory (0257). With half, the caches of one such program can take up to 38% of the machine's memory. With three quarters it would be 56%, and that memory comes back only when the program itself needs it. Other programs on the machine would have to do without it.

| Cost | Before | Now |
| --- | ---: | ---: |
| `get()`, in instructions | 21 | 26 |
| a collection with 100,000 soft references | 2.1 ms | 3.9 ms |
| all four steps before an `OutOfMemoryError`, with 100,000 soft references | | 10.4 ms |
| size of a `SoftReference` | | 8 bytes more |

Hello World keeps its size. The mark loop for other objects is unchanged.

## What is given up

- The exact order of uses between two collections.
- When many newer references lead to data that is too large, older ones with little data can go too, although they would fit.
- Memory that only a cache holds is given back only when the rest of the program needs the room.

## What would reopen it

- A real service whose slowest requests come from cleared caches.
- A program that loses small cache entries because many newer ones lead to the same large data.
- Measurements that show a better share or need a finer order.
