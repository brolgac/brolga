import java.util.Map;
import java.util.function.Supplier;

// getName, getSimpleName and getCanonicalName for classes whose own declared names contain `$`,
// across top-level, member, local and anonymous classes and arrays of them.
record Price$USD(int cents) {
}

public class ClassNamesDollar {
    static class Plain {
        class Member {
            class Deeper {
            }
        }
    }

    static class Dol$lar {
        static class In$ner {
            static class $ {
            }
        }

        class Mem$ber {
        }

        interface I$face {
        }

        enum E$num {
            A$ {
                @Override
                String tag() {
                    return "a";
                }
            },
            B;

            String tag() {
                return "b";
            }
        }

        record R$ec(int x) {
        }
    }

    static class $Lead {
        static class Trail$ {
        }
    }

    static String show(Class<?> c) {
        return c.getName() + " | " + c.getSimpleName() + " | " + c.getCanonicalName();
    }

    static void print(Class<?> c) {
        System.out.println(show(c));
    }

    static Object local() {
        class Loc$al {
            class Mem$InLocal {
            }
        }
        print(Loc$al.class);
        print(Loc$al.Mem$InLocal.class);
        print(new Loc$al[0].getClass());
        return new Loc$al();
    }

    static Object anonymous() {
        Supplier<String> s = new Supplier<>() {
            @Override
            public String get() {
                return "x";
            }
        };
        print(s.getClass());
        Object o = new Object() {
            class In$Anon {
            }

            @Override
            public String toString() {
                print(In$Anon.class);
                return "anon";
            }
        };
        o.toString();
        return o;
    }

    public static void main(String[] args) {
        print(ClassNamesDollar.class);
        print(Price$USD.class);
        System.out.println(new Price$USD(7));
        System.out.println(new Dol$lar.R$ec(8));
        record Loc$Rec(int a, String b) {
        }
        System.out.println(new Loc$Rec(1, "x"));
        print(Loc$Rec.class);
        print(Plain.class);
        print(Plain.Member.class);
        print(Plain.Member.Deeper.class);
        print(Dol$lar.class);
        print(Dol$lar.In$ner.class);
        print(Dol$lar.In$ner.$.class);
        print(Dol$lar.Mem$ber.class);
        print(Dol$lar.I$face.class);
        print(Dol$lar.E$num.class);
        print(Dol$lar.E$num.A$.getClass());
        print(Dol$lar.E$num.B.getClass());
        print(Dol$lar.R$ec.class);
        print($Lead.class);
        print($Lead.Trail$.class);
        print(Dol$lar.In$ner.$[].class);
        print(Dol$lar.Mem$ber[][].class);
        print(Map.Entry.class);
        print(int.class);
        print(int[][].class);
        print(String[].class);
        local();
        anonymous();
        Class<?> absent = args.length > 5 ? String.class : null;
        try {
            System.out.println(absent.getSimpleName());
        } catch (NullPointerException e) {
            System.out.println("simple null receiver");
        }
        try {
            System.out.println(absent.getCanonicalName());
        } catch (NullPointerException e) {
            System.out.println("canonical null receiver");
        }
    }
}
