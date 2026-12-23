public class Tally implements Tallied {
    public int counted() {
        return Tallied.super.count();
    }
}
