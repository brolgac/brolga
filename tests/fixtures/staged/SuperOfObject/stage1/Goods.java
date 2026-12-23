public abstract class Goods implements Weighed, Priced {
    @Override
    public int charge() {
        return 3;
    }
}
