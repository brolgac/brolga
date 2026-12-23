public class Uncloneable extends Gone {
    public String cloning() {
        try {
            return "cloned " + super.clone();
        } catch (Exception e) {
            // Gone's `clone` declares no exception, and `Object`'s is what runs once it is gone.
            return "not cloneable " + e.getClass().getName() + " " + e.getMessage();
        }
    }
}
