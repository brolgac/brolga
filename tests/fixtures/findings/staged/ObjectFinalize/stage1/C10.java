// Loses finalize in stage2. Public, so javac adds no bridge to D10.
public class C10 implements I10 {
    public void finalize() {}
}
