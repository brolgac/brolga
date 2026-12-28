package brolga.internal.foreign;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.PaddingLayout;
import java.lang.foreign.StructLayout;
import java.lang.foreign.UnionLayout;
import java.lang.invoke.MethodHandle;
import java.util.List;

/** Member layouts, one after the other in a struct and on top of each other in a union. */
public abstract class Group extends Shape {
    final List<MemoryLayout> members;
    /** The widest alignment of a member, or 1 with no members. */
    final long widest;

    private Group(long size, long alignment, String name, List<MemoryLayout> members, long widest) {
        super(size, alignment, name);
        this.members = members;
        this.widest = widest;
    }

    public static StructLayout struct(MemoryLayout... elements) {
        List<MemoryLayout> members = List.of(elements);
        long size = 0;
        long widest = 1;
        for (MemoryLayout member : members) {
            if (size % member.byteAlignment() != 0) {
                throw new IllegalArgumentException("Invalid alignment constraint for member layout: " + member);
            }
            if (member.byteSize() > Long.MAX_VALUE - size) {
                throw new IllegalArgumentException("Layout size exceeds Long.MAX_VALUE");
            }
            size += member.byteSize();
            widest = Math.max(widest, member.byteAlignment());
        }
        return new Struct(size, widest, null, members, widest);
    }

    public static UnionLayout union(MemoryLayout... elements) {
        List<MemoryLayout> members = List.of(elements);
        long size = 0;
        long widest = 1;
        for (MemoryLayout member : members) {
            size = Math.max(size, member.byteSize());
            widest = Math.max(widest, member.byteAlignment());
        }
        return new Union(size, widest, null, members, widest);
    }

    public List<MemoryLayout> memberLayouts() {
        return members;
    }

    @Override
    long naturalAlignment() {
        return widest;
    }

    /** The handle of a call with a struct or union. */
    final MethodHandle link(Region function, Signature signature, int variadic, boolean captures, boolean errno) {
        return Route.link(function, signature, variadic, captures, errno);
    }

    /** The offset rounded up to a multiple of {@code alignment}, a power of two. */
    static long aligned(long offset, long alignment) {
        return (offset + alignment - 1) & -alignment;
    }

    /** The members without their names. */
    final List<MemoryLayout> unnamedMembers() {
        MemoryLayout[] unnamed = new MemoryLayout[members.size()];
        for (int i = 0; i < unnamed.length; i++) {
            unnamed[i] = ((Shape) members.get(i)).unnamed();
        }
        return List.of(unnamed);
    }

    final void checkSize(long natural) {
        if (size != natural) {
            throw new IllegalArgumentException(
                    "Layout '" + this + "' has unexpected size: " + size + " != " + natural);
        }
    }

    @Override
    boolean sameContents(Shape other) {
        return ((Group) other).members.equals(members);
    }

    final String joined(String between) {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < members.size(); i++) {
            if (i > 0) {
                text.append(between);
            }
            text.append(members.get(i));
        }
        return text.append(']').toString();
    }

    final long checkedAlignment(long byteAlignment) {
        if (!isPowerOfTwo(byteAlignment) || byteAlignment < widest) {
            throw new IllegalArgumentException("Invalid alignment constraint");
        }
        return byteAlignment;
    }

    private static final class Struct extends Group implements StructLayout {
        Struct(long size, long alignment, String name, List<MemoryLayout> members, long widest) {
            super(size, alignment, name, members, widest);
        }

        @Override
        Shape with(String name, long alignment) {
            return new Struct(size, alignment, name, members, widest);
        }

        @Override
        String body() {
            return joined("");
        }

        /**
         * As a JVM accepts a struct: each member at the first offset its alignment allows after
         * the last one that is not padding, and no more room at the end than the alignment asks.
         */
        @Override
        void checkLinkable() {
            super.checkLinkable();
            long offset = 0;
            long end = 0;
            boolean onlyPadding = true;
            for (MemoryLayout member : members) {
                Shape shape = (Shape) member;
                long expected = aligned(end, shape.alignment);
                if (offset != expected) {
                    throw new IllegalArgumentException("Member layout '" + member + "', of '" + this
                            + "' found at unexpected offset: " + offset + " != " + expected);
                }
                shape.checkLinkable();
                offset += shape.size;
                if (!(member instanceof PaddingLayout)) {
                    end = offset;
                    onlyPadding = false;
                }
            }
            if (onlyPadding && !members.isEmpty()) {
                throw new IllegalArgumentException(
                        "Layout '" + this + "' is non-empty and only has padding layouts");
            }
            checkSize(aligned(end, alignment));
        }

        @Override
        void addMembers(long at, Members found) {
            long offset = at;
            for (MemoryLayout member : members) {
                Shape shape = (Shape) member;
                shape.addMembers(offset, found);
                offset += shape.size;
            }
        }

        @Override
        Shape unnamed() {
            return new Struct(size, alignment, null, unnamedMembers(), widest);
        }

        @Override
        public Struct withName(String name) {
            return (Struct) super.withName(name);
        }

        @Override
        public Struct withoutName() {
            return (Struct) super.withoutName();
        }

        @Override
        public Struct withByteAlignment(long byteAlignment) {
            return (Struct) with(nameOrNull(), checkedAlignment(byteAlignment));
        }
    }

    private static final class Union extends Group implements UnionLayout {
        Union(long size, long alignment, String name, List<MemoryLayout> members, long widest) {
            super(size, alignment, name, members, widest);
        }

        @Override
        Shape with(String name, long alignment) {
            return new Union(size, alignment, name, members, widest);
        }

        @Override
        String body() {
            return joined("|");
        }

        /**
         * As a JVM accepts a union: at most one padding, which makes it as large as its alignment
         * asks and is there only when no other member does.
         */
        @Override
        void checkLinkable() {
            super.checkLinkable();
            long largest = 0;
            MemoryLayout padding = null;
            int paddings = 0;
            for (MemoryLayout member : members) {
                ((Shape) member).checkLinkable();
                if (member instanceof PaddingLayout) {
                    padding = member;
                    paddings++;
                } else {
                    largest = Math.max(largest, member.byteSize());
                }
            }
            if (paddings > 1) {
                throw new IllegalArgumentException("More than one padding in " + this);
            }
            if (paddings == 1 && padding.byteSize() <= largest) {
                throw new IllegalArgumentException("Superfluous padding " + padding + " in " + this);
            }
            checkSize(aligned(largest, alignment));
        }

        @Override
        void addMembers(long at, Members found) {
            for (MemoryLayout member : members) {
                ((Shape) member).addMembers(at, found);
            }
        }

        @Override
        Shape unnamed() {
            return new Union(size, alignment, null, unnamedMembers(), widest);
        }

        @Override
        public Union withName(String name) {
            return (Union) super.withName(name);
        }

        @Override
        public Union withoutName() {
            return (Union) super.withoutName();
        }

        @Override
        public Union withByteAlignment(long byteAlignment) {
            return (Union) with(nameOrNull(), checkedAlignment(byteAlignment));
        }
    }
}
