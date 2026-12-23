public class Square implements Shaped {
    public int counted() {
        return Shaped.super.sides();
    }
}
