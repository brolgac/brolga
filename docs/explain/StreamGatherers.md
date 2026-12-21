# StreamGatherers

This library does not have `Stream.gather`, `Gatherer` or `Gatherers`.

For a one-to-one transform use `stream.map(f)`; for filtering use `stream.filter(p)`. For fixed windows, collect into a list and index it in a loop. Those choices do not reproduce every gatherer’s state or parallel behavior.

```java
static void exampleStreamGatherers() throws Exception {
    System.out.println(java.util.stream.Stream.of(1, 2, 3).map(n -> n + 1).filter(n -> n > 2).toList());
    List<Integer> items = List.of(1, 2, 3, 4);
    for (int i = 0; i < items.size(); i += 2) System.out.println(items.subList(i, Math.min(i + 2, items.size())));
}
```
