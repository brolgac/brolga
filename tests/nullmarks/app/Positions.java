package app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/** A null annotation at each kind of place in a type, none of which may refuse the class file. */
public class Positions<A extends @Nullable Object & @Nullable Comparable<@Nullable String>>
        extends ArrayList<@Nullable String>
        implements Comparable<@Nullable Positions<?>> {
    static class Outer<X extends @Nullable Object> {
        class Middle<Y extends @Nullable Object> {
            class Last {}

            class Generic<Z extends @Nullable Object> {}
        }

        static class Flat<W extends @Nullable Object> {
            class Under {}
        }
    }

    class Mine {}

    @Nullable Outer<@Nullable String>.Middle<@Nullable Integer>.Last last;
    Outer<@Nullable String>.@Nullable Middle<Integer> outerOfLast;
    Outer<String>.Middle<Integer>.@Nullable Generic<@Nullable Long> generic;
    Outer<String>.Middle<List<@Nullable String>[]>.Generic<? extends int @Nullable []> deep;
    Outer.@Nullable Flat<@Nullable String> flat;
    Outer.Flat<@Nullable String>.@Nullable Under under;
    Map<@Nullable String, Map<? super @Nullable Integer, @Nullable List<@Nullable Long[]>>> map;
    List<?> @Nullable [][] lists;
    List<Map.@Nullable Entry<String, @Nullable String>> entries;
    List<Positions<A>.@Nullable Mine> mine;
    Positions<A>.@Nullable Mine[] mines;
    @Nullable A first;
    A[] all;
    List<? extends @Nullable A> some;
    @Nullable int primitive;
    int @Nullable [] @Nullable [] grid;

    <B extends Comparable<? super @Nullable B> & java.io.Serializable, C extends @Nullable List<B>>
            @Nullable List<? extends B> generics(
                    C given, List<@Nullable B @Nullable []> arrays, B... rest)
                    throws @Nullable IOException {
        Object cast = (@Nullable String) null;
        List<@Nullable String> local = new ArrayList<@Nullable String>();
        boolean is = cast instanceof @NonNull String;
        return null;
    }

    Outer<String>.Middle<Integer>.@Nullable Last make(
            Outer<String>.@Nullable Middle<Integer> maybeMiddle, Positions<A>.@Nullable Mine[] mines) {
        class Local<L extends @Nullable Object> {
            Local<@Nullable L> next;
            List<L @Nullable []> arrays;
            @Nullable Local<L> self;

            class Within {
                @Nullable Within self;
                Local<L>.@Nullable Within again;

                <M extends @Nullable L> void take(M value, @Nullable Within maybeOther) {}
            }
        }
        java.util.function.BiConsumer<List<@Nullable String>, int[]> consumer =
                (List<@Nullable String> names, int @Nullable [] maybeCounts) -> {};
        return null;
    }

    @Override
    public int compareTo(@Nullable Positions<?> maybeOther) {
        return 0;
    }
}
