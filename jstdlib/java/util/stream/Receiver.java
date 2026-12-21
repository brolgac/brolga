package java.util.stream;

/** The receiving end of one stage of an object pipeline, built when the terminal operation starts. */
interface Receiver<T> {
    /** Takes the next element. False means this stage and everything after it want no more. */
    boolean take(T item);

    /** Called once when no element will follow, whether the source ran out or a take said stop. */
    void done();
}
