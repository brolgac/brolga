//! Fully marked programs for the null checker: acceptance implies no JVM null dereference.
use crate::rng::Rng;

/// The seeds below this one include every written case.
pub const SEEDS: u64 = 117;

/// Generates one closed program. Nullable values reach tests, joins, handlers and every sink.
pub fn generate(seed: u64) -> String {
    let mut rng = Rng::new(seed);
    let nullable = if seed < 24
        || (80..SEEDS).contains(&seed)
        || seed == 62
        || seed % 36 >= 27
        || rng.chance(75)
    {
        "@Nullable "
    } else {
        ""
    };
    let value = if seed == 62
        || (80..SEEDS).contains(&seed)
        || (seed >= 24 && matches!(seed % 36, 27 | 29 | 33 | 34 | 35))
    {
        "null"
    } else if matches!(seed, 2 | 28 | 30) {
        "new Box()"
    } else if seed < 24 || rng.chance(65) {
        "null"
    } else {
        "new Box()"
    };
    let safe = seed >= 24 && rng.chance(35);
    let prefix = if safe {
        "if (x == null) x = new Box();"
    } else {
        ""
    };
    let body = match if seed < 24 || (80..SEEDS).contains(&seed) { seed } else { seed % 36 } {
        100 => "boolean ok=(x!=null)^true;Runnable r=new Runnable(){public void run(){if(ok)x.n++;}};r.run();".into(),
        101 => "boolean ok=x==null;class L{void go(){if(ok)x.n++;}}new L().go();".into(),
        102 => "Flags f=new Flags();f.ok=x!=null;f.set();if(f.ok)x.n++;".into(),
        103 => "Flags f=new Flags();Flags g=same(f);f.ok=x!=null;g.ok=true;if(f.ok)x.n++;".into(),
        104 => "Flags f=new Flags();f.ok=x==null;if(f.ok)x.n++;".into(),
        105 => "if((x instanceof Box)^true)x.n++;".into(),
        106 => "if(java.util.Objects.nonNull(x)^true)x.n++;".into(),
        107 => "if(has(x)^true)x.n++;".into(),
        // The test turns the `true` of seeds 108 and 109 into a 2, which the JVM narrows
        // to `false`.
        108 => "Flags f=new Flags();if(x==null)f.raw=true;else f.raw=false;if(!f.raw)x.n++;".into(),
        109 => "if(!isMissing(x))x.n++;".into(),
        110 => "Flags.shared=x!=null;Flags.setShared();if(Flags.shared)x.n++;".into(),
        111 => "Flags f=new Flags();Thread t=new Thread(()->{while(!ready)Thread.onSpinWait();f.busy=false;});t.start();f.busy=true;ready=true;while(f.busy){}x.n++;".into(),
        112 => "Flags f=new Flags();Thread t=new Thread(()->{while(!ready)Thread.onSpinWait();f.busy=false;release=true;});t.start();f.busy=true;ready=true;while(!release){}if(!f.busy)x.n++;".into(),
        // The test turns this `true` into a 2 as well.
        113 => "boolean m;if(x==null)m=true;else m=false;Runnable r=()->{if(!m)x.n++;};r.run();".into(),
        // The test moves the call of the superclass's constructor before the captured
        // variables are stored.
        114 => "boolean m=x==null;Box y=new Box();new Initing(){void init(){if(!m)y.n++;}};".into(),
        115 => "Parent.touch();".into(),
        116 => "new Impl().go();".into(),
        98 => "maybeField=unknown();maybeField.n++;".into(),
        99 => "elements=new Box[]{null};elements[0].n++;".into(),
        97 => "Box a=new Box(),b=new Box(),c=new Box();class I{final @Nullable Box val$slot;I(@Nullable Box value){val$slot=value;}void go(@Nullable Box a,@Nullable Box b,@Nullable Box c){boolean ok=(a!=null)&(b!=null)&(c!=null);Runnable r=()->{if(ok)this.val$slot.n++;};r.run();}}new I(null).go(a,b,c);".into(),
        95 => "maybeField=new Box();if(maybeField!=null){try{clearAndThrow();}catch(Boom e){maybeField.n++;}}".into(),
        96 => "Thread t=new Thread(()->{synchronized(lock){ready=true;while(!release)Thread.onSpinWait();maybeField=null;}});t.start();while(!ready)Thread.onSpinWait();maybeField=new Box();if(maybeField!=null){release=true;synchronized(lock){maybeField.n++;}}".into(),
        94 => "MutableHolder a=new MutableHolder();MutableHolder b=alias(a);if(a.value!=null&&b.value!=null){a.value=null;b.value.n++;}".into(),
        80 => "maybeField=new Box();if(maybeField!=null){clear();maybeField.n++;}".into(),
        81 => "Holder h=new Holder(null);Holder g=new Holder(new Box());if(g.value!=null)h.value.n++;".into(),
        82 => "maybeField=new Box();if(maybeField!=null){if(yes())maybeField=null;maybeField.n++;}".into(),
        83 => "maybeField=new Box();for(int i=0;i<2;i++){if(i==0&&maybeField==null)return;maybeField.n++;maybeField=null;}".into(),
        84 => "boolean ok=x!=null;Runnable r=()->{if(ok){Box y=null;y.n++;}};r.run();".into(),
        85 => "boolean ok=(x!=null)|true;if(ok)x.n++;".into(),
        86 => "boolean ok=(x!=null)&false;if(!ok)x.n++;".into(),
        87 => "boolean ok=(x!=null)^true;if(ok)x.n++;".into(),
        88 => "maybeField=new Box();if(maybeField!=null){synchronized(Main.class){clear();maybeField.n++;}}".into(),
        89 => "maybeField=new Box();if(maybeField!=null){try{clear();throw new Boom();}catch(Boom e){maybeField.n++;}}".into(),
        90 => "maybeField=new Box();if(maybeField!=null){new Initializer(maybeField.n);}".into(),
        91 => "maybeField=new Box();if(maybeField!=null){int n=Initializer.n;maybeField.n++;}".into(),
        92 => "maybeField=new Box();if(maybeField!=null){Initializer.n=2;maybeField.n++;}".into(),
        93 => "maybeField=new Box();if(maybeField!=null){Initializer.run();maybeField.n++;}".into(),
        0 => format!("Box y = new Box(); if (yes()) y = x; {prefix} y.n++;"),
        1 => "Box y = new Box(); try { y = x; throw new Boom(); } catch (Boom e) { y.n++; }".into(),
        2 => format!("if (x != null) {{ x = {value}; x.n++; }}"),
        3 => format!("{prefix} x.n++;"),
        4 => format!("{prefix} x.touch();"),
        5 => format!("{prefix} int[] a = x == null ? null : new int[1]; a[0]++;"),
        6 => format!("{prefix} int[] a = x == null ? null : new int[1]; int n = a.length;"),
        7 => format!("{prefix} synchronized(x) {{}}"),
        8 => "@Nullable Boom b = yes() ? null : new Boom(); throw b;".into(),
        9 => format!("{prefix} take(x);"),
        10 => format!("{prefix} field = x; field.n++;"),
        11 => "result(x).n++;".into(),
        12 => "if (x == null) x.n++;".into(),
        13 => {
            "try { java.util.Objects.requireNonNull(x); } catch (NullPointerException e) { x.n++; }"
                .into()
        }
        14 => format!("Box y = new Box(); x=y; x={value}; if (y != null) x.n++;"),
        15 => "Box y=new Box(); for(int i=0;i<2;i++) { y.n++; y=x; }".into(),
        16 => "switch(yes()?1:2) { case 1: x=null; break; default: x=new Box(); } x.n++;".into(),
        17 => "Box y=x; if(x!=null) y.n++;".into(),
        18 => "if(x instanceof Box) x.n++;".into(),
        19 => "if(x==null) return; x.n++;".into(),
        20 => format!("{prefix} int[] a = x == null ? null : new int[1]; a[0] = 1;"),
        21 => format!("{prefix} x.n = 1;"),
        22 => "maybeField=x; if(maybeField!=null) maybeField.n++;".into(),
        24 => "switch(x) { case Box b when b.n>0: break; case null, default: x.n++; }".into(),
        25 => "switch(x) {case null: x.n++; break; default: break;}".into(),
        26 if seed == 62 => {
            "class I { void run(int n) {if(n==0)x.n++;else new I().run(n-1);} }new I().run(1);"
                .into()
        }
        26 => "Box y=x; Runnable r=()->{if(y!=null)x.n++;};r.run();".into(),
        27 => "Box y=new Box(); Runnable r=()->{if(y!=null)x.n++;};r.run();".into(),
        28 => "boolean ok=x!=null; x=null; if(ok)x.n++;".into(),
        29 => "boolean ok=x!=null; ok=true; if(ok)x.n++;".into(),
        30 => "Holder h=new Holder(x); if(h.value!=null){h=new Holder(null); h.value.n++;}".into(),
        31 => "maybeField=new Box();if(maybeField!=null){clear();maybeField.n++;}".into(),
        32 => "log(x);x.n++;".into(),
        33 => "early(x);x.n++;".into(),
        34 => {
            "try { Integer.parseInt(\"bad\"); if(x==null)return; }catch(RuntimeException e){x.n++;}"
                .into()
        }
        35 => "try {java.util.Objects.requireNonNull(x);}catch(RuntimeException e){x.n++;}".into(),
        _ => "maybeField=new Box(); if(maybeField!=null) {clear(); maybeField.n++;}".into(),
    };
    format!(
        "import org.jspecify.annotations.*;\n@NullMarked public class Main {{\n static class Box {{int n; void touch() {{n++;}}}}\n @NullUnmarked static Box unknown(){{return null;}} static @Nullable Box[] elements=new Box[0]; static class MutableHolder {{@Nullable Box value=new Box();}} static MutableHolder alias(MutableHolder h){{return h;}} static class Holder {{ final @Nullable Box value; Holder(@Nullable Box x){{value=x;}} }}\n static class Flags {{volatile boolean busy;boolean ok,raw;static boolean shared;void set(){{ok=true;}}static void setShared(){{shared=true;}}}} static Flags same(Flags f){{return f;}} static boolean has(@Nullable Box x){{return x!=null;}} static boolean isMissing(@Nullable Box x){{if(x==null)return true;return false;}}\n static abstract class Initing {{Initing(){{init();}} abstract void init();}} static class Parent {{static int n; static void touch(){{}} static {{Thread t=new Thread(new Runner(new Child()));t.start();while(!ready)Thread.onSpinWait();maybeField=null;n=1;}}}} static class Child extends Parent {{void go(){{maybeField=new Box();ready=true;int k=Parent.n;maybeField.n++;}}}} static class Runner implements Runnable {{final Child child;Runner(Child c){{child=c;}} public void run(){{child.go();}}}} interface Uses {{int n=Initializer.init();}} static class Impl implements Uses {{void go(){{maybeField=new Box();if(maybeField!=null){{int k=Uses.n;maybeField.n++;}}}}}}\n static void log(@Nullable Box x){{}} static void early(@Nullable Box x){{if(x==null)return;x.n++;}}\n static class Boom extends RuntimeException {{}}\n static Box field=new Box();\n static @Nullable Box maybeField;\n static final Object lock=new Object(); static volatile boolean ready,release; static void clearAndThrow(){{maybeField=null;throw new Boom();}} static class Initializer {{Initializer(){{}} Initializer(int value){{}} static int n=init(); static int init(){{clear();return 1;}} static void run(){{}}}} static void clear() {{maybeField=null;}}\n static boolean yes() {{return true;}}\n static void take(Box x) {{x.n++;}}\n static Box result(@Nullable Box x) {{return x;}}\n static {nullable}Box source() {{return {value};}}\n public static void main(String[] args) {{ {nullable}Box x=source(); {body} }}\n}}\n"
    )
}

/// Every dereference is guarded, including uses through copies and inside captures.
pub fn generate_safe(seed: u64) -> String {
    let mut rng = Rng::new(seed);
    let mut body = String::from("int n=0;");
    for index in 0..(2 + rng.below(8)) {
        let use_ = match rng.below(51) {
            0 => "if(x!=null)n+=x.length();",
            1 => "if(x==null)return n; n+=x.length();",
            2 => "n+=switch(x){case null->0;case \"a\"->x.length();default->x.length();};",
            3 => "if(x instanceof String s)n+=x.length()+s.length();",
            4 => "{String y=x;if(y!=null)n+=x.length();}",
            5 => "{boolean ok=x!=null;if(ok)n+=x.length();}",
            6 => "{boolean ok=false;String y=null;if(x!=null){y=x;ok=true;}if(ok)n+=y.length();}",
            7 => {
                "try{if(x==null)return n;Integer.parseInt(\"bad\");}catch(NumberFormatException e){n+=x.length();}"
            }
            8 => "if(java.util.Objects.nonNull(x))n+=x.length();",
            9 => "if(java.util.Objects.isNull(x))return n;n+=x.length();",
            10 => "if(String.class.isInstance(x))n+=x.length();",
            11 => "if(\"a\".equals(x))n+=x.length();",
            12 => "{Holder h=new Holder(x);if(h.value!=null)n+=h.value.length();}",
            13 => "if(has(x))n+=x.length();",
            14 => "try{check(x);}catch(IllegalArgumentException e){return n;}n+=x.length();",
            15 => "try{state(x!=null);}catch(IllegalArgumentException e){return n;}n+=x.length();",
            17 => "if(SV!=null)n+=SV.length();",
            18 => "n+=new Holder(x).length();",
            19 => {
                "try{new Holder(x).consume(x);}catch(IllegalArgumentException e){return n;}n+=x.length();"
            }
            20 => "if(new Holder(x).present(x))n+=x.length();",
            21 => "if(!absent(x))n+=x.length();",
            22 => "{Mutable h=new Mutable(x);if(h.value!=null)n+=h.value.length();}",
            23 => "{Mutable h=new Mutable(x);h.value=\"a\";n+=h.value.length();}",
            24 => "{boolean ok=x!=null;Runnable r=()->{if(ok)x.length();};r.run();}",
            25 => "{boolean ok=(x!=null)|false;if(ok)n+=x.length();}",
            26 => "{boolean ok=(x!=null)&true;if(ok)n+=x.length();}",
            27 => "{boolean missing=(x!=null)^true;if(!missing)n+=x.length();}",
            28 => "n+=new Mutable(x).lazy().length();",
            29 => "n+=new Mutable(x).locked().length();",
            30 => {
                "{Mutable h=new Mutable(x);java.util.Objects.requireNonNull(h.value=\"a\");n+=h.value.length();}"
            }
            31 => {
                "{Mutable h=new Mutable(x);if(h.value!=null){int[] a={1};int z=a.length+a[0];String y=(String)h.value;n+=h.value.length()+z;}}"
            }
            32 => "{Mutable h=new Mutable(x);if(h.value!=null){h.other=null;n+=h.value.length();}}",
            33 => {
                "{Mutable h=new Mutable(x);h.items=new String[]{x};String y=h.items[0];if(y!=null)n+=y.length();}"
            }
            34 => {
                "{boolean ok=x!=null;Runnable r=new Runnable(){public void run(){if(ok)x.length();}};r.run();}"
            }
            35 => "{boolean ok=x!=null;class L{void go(){if(ok)x.length();}}new L().go();}",
            36 => "{Flags h=new Flags();h.ok=x!=null;if(h.ok)n+=x.length();}",
            37 => "{Flags.shared=x!=null;if(Flags.shared)n+=x.length();}",
            38 => "{Flags h=new Flags();h.ok=false;if(x!=null)h.ok=true;if(h.ok)n+=x.length();}",
            39 => "{Flags h=new Flags();h.ok=x instanceof String;if(h.ok)n+=x.length();}",
            40 => "{boolean missing=(x instanceof String)^true;if(!missing)n+=x.length();}",
            41 => "{boolean missing=java.util.Objects.nonNull(x)^true;if(!missing)n+=x.length();}",
            42 => "{boolean present=java.util.Objects.isNull(x)^true;if(present)n+=x.length();}",
            43 => "{boolean missing=String.class.isInstance(x)^true;if(!missing)n+=x.length();}",
            44 => "{boolean missing=\"a\".equals(x)^true;if(!missing)n+=x.length();}",
            45 => "{boolean missing=has(x)^true;if(!missing)n+=x.length();}",
            46 => "{Flags h=new Flags();if(java.util.Objects.nonNull(x)&h.yes())n+=x.length();}",
            47 => "{Flags h=new Flags();h.seen=x!=null;if(h.seen)n+=x.length();}",
            48 => "n+=new Derived(x).read();",
            49 => "n+=new Derived(x).anon(x);",
            50 => {
                "{Flags h=new Flags();for(int i=0;i<2;i++){if(h.seen&&x==null)continue;if(h.seen)n+=x.length();}}"
            }
            _ => "{String y=x;Runnable r=()->{if(y!=null)x.length();};r.run();}",
        };
        body.push_str(&format!("{{int k{index}={index};{use_}}}"));
    }
    let static_present = if seed.is_multiple_of(2) {
        "true"
    } else {
        "false"
    };
    format!(
        "import org.jspecify.annotations.*; @NullMarked public class Main {{ static final @Nullable String SV=initial({static_present}); static @Nullable String initial(boolean present){{return present?\"a\":null;}} static boolean absent(@Nullable String x){{return x==null;}} static class Base {{static int n=1;}} static final class Derived extends Base {{@Nullable String value;Derived(@Nullable String x){{value=x;}} int read(){{if(value!=null){{int k=Base.n;return value.length();}}return 0;}} int anon(@Nullable String x){{boolean ok=x!=null;int[] out={{0}};Runnable r=new Runnable(){{public void run(){{if(ok&&value!=null)out[0]=x.length();}}}};r.run();return out[0];}}}} static final class Flags {{volatile boolean seen;boolean ok;static boolean shared;boolean yes(){{return true;}}}} static final class Mutable {{@Nullable String value; @Nullable String other;@Nullable String[] items=new String[0];Mutable(@Nullable String x){{value=x;}}String lazy(){{if(value==null)synchronized(this){{if(value==null)value=\"a\";}}return value;}} synchronized String locked(){{if(value==null)value=\"a\";return value;}}}} static final class Holder {{final @Nullable String value;Holder(@Nullable String x){{value=x;}} int length(){{if(value==null)return 0;return value.length();}} final boolean present(@Nullable String x){{return x!=null;}} private void ensure(@Nullable String x){{if(x==null)throw new IllegalArgumentException();}} int consume(@Nullable String x){{ensure(x);return x.length();}} }} static boolean has(@Nullable String x){{return x!=null;}} static void check(@Nullable String x){{if(x==null)throw new IllegalArgumentException();}} static void state(boolean b){{if(!b)throw new IllegalArgumentException();}} static int f(@Nullable String x){{{body}return n;}} public static void main(String[] args){{System.out.println(f(null)+f(\"a\")+f(\"abc\"));}} }}"
    )
}
