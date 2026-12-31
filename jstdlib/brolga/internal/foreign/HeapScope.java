package brolga.internal.foreign;

import java.lang.foreign.MemorySegment;

/**
 * The scope of the segments over one array, which are alive as long as they are reachable.
 * ForeignArrays: two are equal when they are over the same array.
 */
record HeapScope(Object array) implements MemorySegment.Scope {
    @Override
    public boolean isAlive() {
        return true;
    }

    // Written out: a record's own would call the array's methods through Object's.
    @Override
    public boolean equals(Object other) {
        return other instanceof HeapScope scope && scope.array == array;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(array);
    }
}
