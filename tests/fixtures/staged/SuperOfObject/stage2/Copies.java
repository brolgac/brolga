/** A default `clone` gained later, which `Object`'s still comes before. */
public interface Copies {
    default Object clone() {
        return "Copies' clone";
    }
}
