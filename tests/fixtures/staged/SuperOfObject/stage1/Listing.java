public class Listing implements Listed {
    public int counted() {
        return Listed.super.number();
    }
}
