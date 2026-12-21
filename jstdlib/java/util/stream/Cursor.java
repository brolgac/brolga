package java.util.stream;

/** Feeds a pipeline one source element at a time, for iterator() and spliterator(). */
interface Cursor {
    /**
     * Feeds the next source element through the stages. Returns false once the source is
     * exhausted or the stages want no more, after calling done() on the first receiver.
     */
    boolean step();
}
