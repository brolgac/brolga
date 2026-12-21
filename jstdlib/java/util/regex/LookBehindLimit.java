package java.util.regex;

/**
 * Decides whether a lookbehind body has the bounded maximum length the JVM requires. The rules
 * reproduce what OpenJDK 25 accepts and rejects in probes, overflow quirks included:
 *
 * <ul>
 * <li>A single character adds 1 to a running maximum and \R adds 2, both without an overflow
 *     check. Anchors, lookarounds and \X add nothing.
 * <li>A greedy *, + or {n,} on a single character adds Integer.MAX_VALUE, also unchecked, and
 *     ? on one item, or possessive ? on anything, adds the item's maximum unchecked.
 * <li>Any other repeat of one item adds the item's maximum times the count, in wrapping 32-bit
 *     arithmetic. The body is rejected when the running maximum comes out smaller than before,
 *     so some overflows pass. Possessive repeats of a group, and repeats of a fixed-length group,
 *     work the same way. Repeats of any other group reject it.
 * <li>An alternation, or a greedy or lazy ? on a group, checks each branch from zero. The rest of
 *     the body after it is measured from zero too, and the length before it plus its longest
 *     branch is added back, unchecked, once the enclosing body ends. Bodies end at a branch, a
 *     repeat, an atomic group and the lookbehind itself. The longest branch is -1 when every
 *     branch overflows; an optional group counts as having an empty branch.
 * <li>An atomic group's body counts on from the running maximum, and what it sets aside is added
 *     back when the group ends. A back reference rejects the body.
 * </ul>
 */
final class LookBehindLimit {
    /**
     * The placeholder test for \X, and for a class or property under CANON_EQ. Both are reported
     * as unsupported after parsing, and until then count as variable-length items of no length.
     */
    static final CodePointTest UNMEASURED = cp -> true;

    private int total;
    /** Lengths set aside at alternations, added back when the body ends. */
    private int deferred;
    private boolean bounded = true;

    private LookBehindLimit() {
    }

    static boolean bounded(Rx body) {
        return of(body).bounded;
    }

    /** The maximum length the JVM computes for a bounded body; overflow can leave it negative. */
    static int maxLength(Rx body) {
        return of(body).total;
    }

    private static LookBehindLimit of(Rx rx) {
        LookBehindLimit limit = new LookBehindLimit();
        limit.add(rx);
        limit.total += limit.deferred;
        return limit;
    }

    private void add(Rx rx) {
        switch (rx) {
            case Rx.Empty e -> {
            }
            case Rx.One o -> total += o.test() == UNMEASURED ? 0 : 1;
            case Rx.Literal l -> total += 1;
            case Rx.LineBreak b -> total += 2;
            case Rx.Anchor a -> {
            }
            case Rx.Look l -> {
            }
            case Rx.BackReference b -> bounded = false;
            case Rx.Sequence s -> {
                for (Rx item : s.items()) {
                    add(item);
                }
            }
            case Rx.Capture c -> add(c.body());
            case Rx.Choice c -> {
                // Branches that all overflow leave the longest at -1.
                int longest = -1;
                for (Rx option : c.options()) {
                    LookBehindLimit branch = of(option);
                    bounded &= branch.bounded;
                    longest = Math.max(longest, branch.total);
                }
                setAside(longest);
            }
            case Rx.Atomic a -> {
                int outerDeferred = deferred;
                deferred = 0;
                add(a.body());
                total += deferred;
                deferred = outerDeferred;
            }
            case Rx.Repeat r -> addRepeat(r);
        }
    }

    private void addRepeat(Rx.Repeat r) {
        LookBehindLimit body = of(r.body());
        bounded &= body.bounded;
        boolean group = r.loopsGroup();
        boolean optional = r.min() == 0 && r.max() == 1;
        if (!group) {
            boolean character = r.body() instanceof Rx.Literal
                    || r.body() instanceof Rx.One o && o.test() != UNMEASURED;
            if (character && r.open() && r.mode() == Rx.GREEDY) {
                total += Integer.MAX_VALUE;
            } else if (optional) {
                total += body.total;
            } else {
                addChecked(body.total, r.max());
            }
        } else if (optional && r.mode() == Rx.POSSESSIVE) {
            total += body.total;
        } else if (optional) {
            // An optional group is a choice with an empty branch.
            setAside(Math.max(0, body.total));
        } else if (r.mode() == Rx.POSSESSIVE || Rx.fixedLength(r.body())) {
            addChecked(body.total, r.max());
        } else {
            bounded = false;
        }
    }

    private void setAside(int longest) {
        deferred += total + longest;
        total = 0;
    }

    private void addChecked(int length, int count) {
        int sum = total + length * count;
        if (sum < total) {
            bounded = false;
        } else {
            total = sum;
        }
    }
}
