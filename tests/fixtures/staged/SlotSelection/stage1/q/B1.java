package q;

// Cannot override p.A1.m, which is package-private, so this m opens its own slot.
public class B1 extends p.A1 {
    public int m() {
        return 2;
    }
}
