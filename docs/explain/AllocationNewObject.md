# Allocation:NewObject

A method marked `@NoAllocation` can reach a `new`. The mark promises that the method and everything it calls put nothing on the Java heap, so the build fails.

Make the object before the marked method runs and pass it in, or keep it in a field and reuse it. For a loop over a list, use an index and `get(i)` in place of an iterator.

A record or other object that never leaves the method still counts. An object made to report an exception that leaves the marked method does not.
