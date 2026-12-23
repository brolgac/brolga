public class UnderGoneLower extends GoneLower implements Cloneable {
    public String calls() throws CloneNotSupportedException {
        int hash = super.hashCode();
        String text = super.toString();
        Object copy = super.clone();
        return (hash == System.identityHashCode(this) ? "identity" : "" + hash)
                + " " + (text.startsWith(getClass().getName() + "@") ? "Object's" : text)
                + " " + super.equals(this) + " " + super.equals("text")
                + " " + (copy instanceof String ? copy : copy != this ? "a copy" : "itself")
                + " " + super.getClass().getName();
    }
}
