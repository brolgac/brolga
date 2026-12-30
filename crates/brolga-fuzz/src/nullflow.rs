//! Fully marked programs for the null checker: acceptance implies no JVM null dereference.
use crate::rng::Rng;

/// The seeds below this one include every written case.
pub const SEEDS: u64 = 223;

/// The written cases whose `assert` is wrong. The check accepts them, and they end in a
/// `NullPointerException` only because assertions are off: with `-ea` the `assert` fails. No
/// other accepted program may throw one.
pub const WRONG_ASSERTS: std::ops::Range<u64> = 208..217;

/// Stand-ins for the classes of Guava that the check knows by name, as files beside `Main`.
pub const SUPPORT: [(&str, &str); 2] = [
    (
        "com/google/common/base/Preconditions.java",
        "package com.google.common.base; public final class Preconditions {
 public static <T> T checkNotNull(T t) { if (t == null) throw new NullPointerException(); return t; }
 public static <T> T checkNotNull(T t, Object message) { return checkNotNull(t); } }",
    ),
    (
        "com/google/common/base/Verify.java",
        "package com.google.common.base; public final class Verify {
 public static <T> T verifyNotNull(T t) { if (t == null) throw new IllegalStateException(); return t; }
 public static <T> T verifyNotNull(T t, String message, Object... args) { return verifyNotNull(t); } }",
    ),
];

/// The declarations that the written cases from 117 on use.
const CALLED: &str = r#"
 static class Run { @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) @java.lang.annotation.Target({java.lang.annotation.ElementType.METHOD,java.lang.annotation.ElementType.FIELD,java.lang.annotation.ElementType.PARAMETER}) @interface Nullable {} }
 static class Only { @java.lang.annotation.Target({java.lang.annotation.ElementType.METHOD,java.lang.annotation.ElementType.FIELD,java.lang.annotation.ElementType.PARAMETER}) @interface Nullable {} }
 static class Both { @java.lang.annotation.Target({java.lang.annotation.ElementType.METHOD,java.lang.annotation.ElementType.FIELD,java.lang.annotation.ElementType.PARAMETER,java.lang.annotation.ElementType.TYPE_USE}) @interface Nullable {} }
 static class Gen { @interface Generated {} }
 static @Run.Nullable Box seen() { return null; }
 static class Shelf { @Only.Nullable Box kept; @Both.Nullable Box both; }
 static class Held2 { static int n = drop(); static int drop() { maybeField = null; return 1; } }
 static void sure(@Nullable Box b) { assert b != null; }
 interface Sure { static void sure(@Nullable Box b) { assert b != null : "b"; } }
 interface Seen { @Nullable Box v(); }
 record Flip(@Nullable Box v) implements Seen { static int reads; @Override public @Nullable Box v() { return reads++ == 0 ? v : null; } }
 static class Open { final @Nullable Box v = new Box(); @Nullable Box v() { return v; } }
 static class Shy extends Open { int reads; @Override @Nullable Box v() { return reads++ == 0 ? v : null; } }
 record Rec(@Nullable Box v) {}
 static class CellHolder { Cell cell=new Cell(); Cell cell(){return cell;} void replace(Cell c){cell=c;} }
 static class Left implements Seen { @Nullable Box left=new Box(); public @Nullable Box v(){return left;} }
 static class Right extends Left { @Nullable Box right=new Box(); @Override public @Nullable Box v(){return right;} void erase(){right=null;} }
 static final class Cell { @NullUnmarked Box raw(){return v;} @Nullable Box v = new Box(); @Nullable Box v() { return v; } void drop() { v = null; } }
 static void one() { two(); } static void two() { three(); } static void three() { clear(); }
 static void ping(int n) { if (n > 0) pong(n - 1); } static void pong(int n) { if (n > 0) ping(n - 1); else maybeField = null; }
 static void tick(int n) { if (n > 0) tock(n - 1); else maybeField = null; } static void tock(int n) { if (n > 0) tick(n - 1); }
 static class Quiet { void act() {} } static class Loud extends Quiet { @Override void act() { clear(); } }
 static void invoke(Runnable r) { r.run(); }
 static class Lazy { static int n = drop(); static int drop() { clear(); return 1; } } static void touch() { int n = Lazy.n; }
 static class Talks { @Override public String toString() { clear(); return "t"; } @Override public int hashCode() { clear(); return 1; } }
 static class Dropper { Dropper() { clear(); } }
 static void startAndJoin(Thread t) { t.start(); try { t.join(); } catch (InterruptedException e) {} }
 static void handOver() { release = true; while (!ready) {} }
 static void begin(Thread t) { t.start(); }
 static boolean go, done, claimed;
 static void await(Thread t){try{t.join();}catch(InterruptedException e){throw new Boom();}}
 static void pause(){try{Main.class.wait();}catch(InterruptedException e){throw new Boom();}}
 static synchronized void handOff(){go=true;Main.class.notifyAll();while(!done)pause();}
 static synchronized void awaitGo(){while(!go)pause();}
 static synchronized void finish(){done=true;Main.class.notifyAll();}
 static synchronized boolean claim(){boolean first=!claimed;claimed=true;return first;}
 static java.util.Map<String,Box> map=new java.util.HashMap<>(); static final java.util.Map<String,@Nullable Box> holes=new java.util.HashMap<>(); static final java.util.Deque<Box> queue=new java.util.ArrayDeque<>();
 static void unmap(String k){map.remove(k);} static void take(){queue.poll();}
 static class Odd extends java.util.HashMap<String,Box> {@Override public Box get(Object k){return unknown();}} static final java.util.Map<String,Box> odd=new Odd();
 static volatile @Nullable Box vfield;
 static class Null extends java.util.HashMap<String,Box> {@Override public boolean containsKey(Object k){return true;} @Override public Box get(Object k){return unknown();}}
 static class Swapped {
  java.util.Map<String,Box> byHandle=new java.util.HashMap<>(); volatile java.util.Map<String,Box> byUpdater=new java.util.HashMap<>();
  static final java.lang.invoke.VarHandle HANDLE=handle();
  static java.lang.invoke.VarHandle handle(){try{return java.lang.invoke.MethodHandles.lookup().findVarHandle(Swapped.class,"byHandle",java.util.Map.class);}catch(ReflectiveOperationException e){throw new Boom();}}
  static final java.util.concurrent.atomic.AtomicReferenceFieldUpdater<Swapped,java.util.Map> UPDATER=java.util.concurrent.atomic.AtomicReferenceFieldUpdater.newUpdater(Swapped.class,java.util.Map.class,"byUpdater");
 }
 static java.util.Map<Object,Box> things=new java.util.HashMap<>();
 static class Renews extends Box { Renews(){things=new java.util.HashMap<>();} }
 static class Shifts { static boolean on; @Override public int hashCode(){if(on){on=false;things=new java.util.HashMap<>();}return 1;} }
 static class Clears { @Override public int hashCode(){queue.clear();return 1;} }
 static final java.util.Map<Clears,String> byKey=new java.util.HashMap<>();
 class Part { int n; } static final java.util.Map<String,Main.@Nullable Part> parts=new java.util.HashMap<>(); static final java.util.Deque<Main.@Nullable Part> waiting=new java.util.LinkedList<>();
 static void put(@Nullable Box b){maybeField=b;} static void refill(){maybeField=new Box();}
 @NullUnmarked static void copy(){maybeField=unknown();}
 static class Link {@Nullable Box next;} static Link link=new Link(); static void relink(){link=new Link();}
 static void mix(boolean b){maybeField=b?new Box():null;}
 static @Nullable Box source,moved=new Box(); static void move(){if(source!=null){source=null;moved=source;}}
 static class Held {static int n=hold(); static int hold(){handOff();return 1;}}
 static class Wipes {static int n=wipe(); static int wipe(){map.clear();return 1;}}
"#;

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
        117 => "Flip f=new Flip(new Box());if(f.v()!=null)f.v().n++;".into(),
        118 => "Open o=new Shy();if(o.v()!=null)o.v().n++;".into(),
        119 => "Rec r=new Rec(new Box());if(r.v()!=null){r=new Rec(null);r.v().n++;}".into(),
        120 => "Rec a=new Rec(new Box());Rec b=new Rec(null);if(a.v()!=null)b.v().n++;".into(),
        121 => "Cell c=new Cell();if(c.v()!=null){c.drop();c.v().n++;}".into(),
        122 => "Seen f=new Flip(new Box());if(f.v()!=null)f.v().n++;".into(),
        123 => "maybeField=new java.util.HashMap<String,Box>().get(\"a\");maybeField.n++;".into(),
        124 => "maybeField=!yes()?unknown():java.util.Optional.<Box>empty().orElse(null);maybeField.n++;".into(),
        125 => "maybeField=new Box();if(maybeField!=null){one();maybeField.n++;}".into(),
        126 => "maybeField=new Box();if(maybeField!=null){ping(3);maybeField.n++;}".into(),
        127 => "Quiet q=yes()?new Loud():new Quiet();maybeField=new Box();if(maybeField!=null){q.act();maybeField.n++;}".into(),
        128 => "Runnable r=()->maybeField=null;maybeField=new Box();if(maybeField!=null){invoke(r);maybeField.n++;}".into(),
        129 => "maybeField=new Box();if(maybeField!=null){touch();maybeField.n++;}".into(),
        130 => "Talks t=new Talks();maybeField=new Box();if(maybeField!=null){String s=\"a\"+t;maybeField.n++;}".into(),
        131 => "java.util.List<String> l=java.util.List.of(\"a\");maybeField=new Box();if(maybeField!=null){l.forEach(s->maybeField=null);maybeField.n++;}".into(),
        132 => "java.util.HashMap<Talks,Box> m=new java.util.HashMap<>();maybeField=new Box();if(maybeField!=null){m.put(new Talks(),new Box());maybeField.n++;}".into(),
        133 => "Object t=new Talks();maybeField=new Box();if(maybeField!=null){System.out.println(t);maybeField.n++;}".into(),
        134 => "maybeField=new Box();if(maybeField!=null){new Dropper();maybeField.n++;}".into(),
        135 => "Thread t=new Thread(()->maybeField=null);maybeField=new Box();if(maybeField!=null){startAndJoin(t);maybeField.n++;}".into(),
        136 => "Thread t=new Thread(()->{while(!release)Thread.onSpinWait();maybeField=null;ready=true;});t.start();maybeField=new Box();if(maybeField!=null){handOver();maybeField.n++;}".into(),
        137 => "Thread t=new Thread(()->{maybeField=null;ready=true;});maybeField=new Box();if(maybeField!=null){begin(t);while(!ready){}maybeField.n++;}".into(),
        138 => "maybeField=new Box();if(maybeField!=null){tick(2);maybeField.n++;}".into(),
        // Another task writes: from a thread, a shutdown hook, `main`, a second thread of the
        // checked method's class and an executor.
        139 => "maybeField=new Box();Thread t=new Thread(()->{while(!release)Thread.onSpinWait();maybeField=null;});t.start();if(maybeField!=null){release=true;await(t);maybeField.n++;}".into(),
        140 => "maybeField=new Box();Thread t=new Thread(()->{if(maybeField!=null){handOff();maybeField.n++;}});Runtime.getRuntime().addShutdownHook(new Thread(()->{maybeField=null;finish();await(t);}));t.start();awaitGo();System.exit(0);".into(),
        141 => "maybeField=new Box();Thread t=new Thread(()->{if(maybeField!=null){handOff();maybeField.n++;}});t.start();awaitGo();maybeField=null;finish();await(t);".into(),
        142 => "maybeField=new Box();Runnable r=new Runnable(){public void run(){if(maybeField!=null){if(claim()){handOff();maybeField.n++;}else{maybeField=null;finish();}}}};Thread a=new Thread(r);a.start();awaitGo();Thread b=new Thread(r);b.start();await(b);await(a);".into(),
        143 => "maybeField=new Box();var pool=java.util.concurrent.Executors.newSingleThreadExecutor();pool.execute(()->{awaitGo();maybeField=null;finish();});try{if(maybeField!=null){handOff();maybeField.n++;}}finally{pool.shutdown();}".into(),
        // A `volatile` read in the checked method itself.
        144 => "Thread t=new Thread(()->{while(!release)Thread.onSpinWait();maybeField=null;ready=true;});t.start();maybeField=new Box();if(maybeField!=null){release=true;while(!ready){}maybeField.n++;}".into(),
        // A collection that was asked, and has changed since or was never sure to hold it.
        145 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){map.remove(k);map.get(k).n++;}".into(),
        146 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){unmap(k);map.get(k).n++;}".into(),
        147 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){k=\"b\";map.get(k).n++;}".into(),
        148 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){map=new java.util.HashMap<>();map.get(k).n++;}".into(),
        149 => "String k=\"a\";map.put(k,new Box());for(String key:map.keySet()){map.remove(key);map.get(key).n++;}".into(),
        150 => "queue.add(new Box());if(!queue.isEmpty()){queue.poll();queue.poll().n++;}".into(),
        151 => "if(queue.isEmpty()){queue.peek().n++;}".into(),
        152 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){map.keySet().remove(k);map.get(k).n++;}".into(),
        153 => "String k=\"a\";map.put(k,new Box());java.util.Map<String,Box> other=map;if(map.containsKey(k)){other.clear();map.get(k).n++;}".into(),
        154 => "String k=\"a\";if(yes()||map.containsKey(k)){map.get(k).n++;}".into(),
        155 => "String k=\"a\";holes.put(k,null);if(holes.containsKey(k)){holes.get(k).n++;}".into(),
        156 => "String k=\"a\";map.put(k,new Box());new Thread(()->{awaitGo();map.clear();finish();}).start();if(map.containsKey(k)){handOff();map.get(k).n++;}".into(),
        157 => "String k=\"a\";odd.put(k,new Box());if(odd.containsKey(k)){odd.get(k).n++;}".into(),
        158 => "String k=\"a\";map.put(k,new Box());if(map.containsKey(k)){int w=Wipes.n;map.get(k).n++;}".into(),
        159 => "String k=\"a\";map.putIfAbsent(k,new Box());unmap(k);map.get(k).n++;".into(),
        160 => "queue.add(new Box());if(!queue.isEmpty()){take();queue.peek().n++;}".into(),
        // A class initializer waits for the task that writes.
        161 => "maybeField=new Box();Thread t=new Thread(()->{awaitGo();maybeField=null;finish();});t.start();if(maybeField!=null){int w=Held.n;maybeField.n++;}".into(),
        // The branch where the map was found not to have the key.
        162 => "String k=\"a\";if(map.containsKey(k)){log(null);}else{map.get(k).n++;}".into(),
        // A hand-over through atomics, which brolga keeps in plain fields.
        163 => "maybeField=new Box();var go1=new java.util.concurrent.atomic.AtomicBoolean();var back=new java.util.concurrent.atomic.AtomicBoolean();Thread t=new Thread(()->{while(!go1.get())Thread.onSpinWait();maybeField=null;back.set(true);});t.start();if(maybeField!=null){go1.set(true);while(!back.get()){}maybeField.n++;}".into(),
        // Through the counts of two latches.
        164 => "maybeField=new Box();var go1=new java.util.concurrent.CountDownLatch(1);var back=new java.util.concurrent.CountDownLatch(1);Thread t=new Thread(()->{while(go1.getCount()>0)Thread.onSpinWait();maybeField=null;back.countDown();});t.start();if(maybeField!=null){go1.countDown();while(back.getCount()>0){}maybeField.n++;}".into(),
        // Through concurrent queues.
        165 => "maybeField=new Box();var go1=new java.util.concurrent.ConcurrentLinkedQueue<String>();var back=new java.util.concurrent.ConcurrentLinkedQueue<String>();Thread t=new Thread(()->{while(go1.isEmpty())Thread.onSpinWait();maybeField=null;back.add(\"a\");});t.start();if(maybeField!=null){go1.add(\"a\");while(back.isEmpty()){}maybeField.n++;}".into(),
        // Through the elements of an array and a `VarHandle`.
        166 => "maybeField=new Box();var flags=new boolean[2];var F=java.lang.invoke.MethodHandles.arrayElementVarHandle(boolean[].class);Thread t=new Thread(()->{while(!(boolean)F.getAcquire(flags,0))Thread.onSpinWait();maybeField=null;F.setRelease(flags,1,true);});t.start();if(maybeField!=null){F.setRelease(flags,0,true);while(!(boolean)F.getAcquire(flags,1)){}maybeField.n++;}".into(),
        // Through an interrupt and the end of the thread.
        167 => "maybeField=new Box();Thread t=new Thread(()->{while(!Thread.currentThread().isInterrupted())Thread.onSpinWait();maybeField=null;});t.start();if(maybeField!=null){t.interrupt();while(t.isAlive()){}maybeField.n++;}".into(),
        // A test of a `volatile` field, and a read of another one.
        168 => "vfield=new Box();Thread t=new Thread(()->{while(!release)Thread.onSpinWait();vfield=null;ready=true;});t.start();if(vfield!=null){release=true;while(!ready){}vfield.n++;}".into(),
        // A field that a `VarHandle` stores to holds more than what is assigned to it.
        169 => "Swapped s=new Swapped();Swapped.HANDLE.set(s,new Null());String k=\"a\";if(s.byHandle.containsKey(k)){s.byHandle.get(k).n++;}".into(),
        // The same with a field updater.
        170 => "Swapped s=new Swapped();Swapped.UPDATER.set(s,new Null());String k=\"a\";if(s.byUpdater.containsKey(k)){s.byUpdater.get(k).n++;}".into(),
        // The value of a `putIfAbsent` replaces the map that was read for it.
        171 => "String k=\"a\";things.putIfAbsent(k,new Renews());things.get(k).n++;".into(),
        // A key's `hashCode` replaces the map that is being asked.
        172 => "var k=new Shifts();things.put(k,new Box());Shifts.on=true;if(things.containsKey(k)){things.get(k).n++;}".into(),
        // The value of an inner class is declared `@Nullable`.
        173 => "String k=\"a\";parts.put(k,null);if(parts.containsKey(k)){parts.get(k).n++;}".into(),
        // The element of a queue is.
        174 => "waiting.add(null);if(!waiting.isEmpty()){waiting.peek().n++;}".into(),
        // The read of a walk changes another collection.
        175 => "var k=new Clears();byKey.put(k,\"v\");queue.add(new Box());if(!queue.isEmpty()){for(Clears c:byKey.keySet()){byKey.get(c);queue.peek().n++;}}".into(),
        // A store of a value that may be null, by way of a parameter, unmarked code and one side
        // of a choice.
        176 => "refill();if(maybeField!=null){put(null);maybeField.n++;}".into(),
        177 => "refill();if(maybeField!=null){copy();maybeField.n++;}".into(),
        178 => "refill();if(maybeField!=null){mix(false);maybeField.n++;}".into(),
        // A store that can't be null still puts another object there.
        179 => "link.next=new Box();if(link.next!=null){relink();link.next.n++;}".into(),
        // What is stored was tested, and a call has ended that test since.
        180 => "source=new Box();if(moved!=null){move();moved.n++;}".into(),
        // A call that stores something leaves a null found before it open.
        181 => "maybeField=null;if(maybeField==null){mix(false);maybeField.n++;}".into(),
        // A hand-over through reference queues, which take no lock.
        182 => "maybeField=new Box();var go1=new java.lang.ref.ReferenceQueue<Box>();var back=new java.lang.ref.ReferenceQueue<Box>();var first=new java.lang.ref.WeakReference<Box>(new Box(),go1);var second=new java.lang.ref.WeakReference<Box>(new Box(),back);Thread t=new Thread(()->{while(go1.poll()==null)Thread.onSpinWait();maybeField=null;second.enqueue();});t.start();if(maybeField!=null){first.enqueue();while(back.poll()==null){}maybeField.n++;}".into(),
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
        // Another library's `@Nullable`, kept for run time or not, on a result, a field and the
        // parameters of a method and of constructors that the source declares fewer of.
        183 => "seen().n++;".into(),
        184 => "new Shelf().kept.n++;".into(),
        185 => "new Shelf().both.n++;".into(),
        186 => "class K{void keep(@Only.Nullable Box b){b.n++;}}new K().keep(x);".into(),
        187 => "class O{class In{In(@Run.Nullable Box b){b.n++;}}}new O().new In(x);".into(),
        188 => "enum E{A(null);E(@Only.Nullable Box b){b.n++;}}E.A.name();".into(),
        // What generated code declares and stores counts for the code that calls it.
        189 => "class K{@Gen.Generated @Nullable Box none(){return null;}}new K().none().n++;".into(),
        190 => "class K{@Gen.Generated void use(Box b){b.n++;}}new K().use(x);".into(),
        191 => "maybeField=new Box();if(maybeField!=null){class K{@Gen.Generated void drop(){maybeField=null;}}new K().drop();maybeField.n++;}".into(),
        192 => "@Gen.Generated class K{@Nullable Box none(){return null;}}new K().none().n++;".into(),
        // What an `assert` assigns, puts or initializes isn't there when assertions are off.
        193 => "Box y=null;assert (y=new Box())!=null;y.n++;".into(),
        194 => "maybeField=null;assert (maybeField=new Box())!=null;maybeField.n++;".into(),
        195 => "String k=\"a\";assert map.putIfAbsent(k,new Box())==null;map.get(k).n++;".into(),
        196 => "assert x!=null||yes();x.n++;".into(),
        197 => "assert x==null:\"\";Box y=x;y.n++;".into(),
        198 => "if(yes()){assert x!=null;}x.n++;".into(),
        199 => "maybeField=new Box();assert maybeField!=null;clear();maybeField.n++;".into(),
        200 => "maybeField=new Box();if(maybeField!=null){assert Held2.n>0;int w=Held2.n;maybeField.n++;}".into(),
        // A field of the same name that `javac` did not make.
        201 => "class Own{static final boolean $assertionsDisabled=Boolean.parseBoolean(\"true\");}if(!Own.$assertionsDisabled){if(x==null)return;}x.n++;".into(),
        // Guava's tests say something of their first argument alone, and only theirs do.
        202 => "try{com.google.common.base.Preconditions.checkNotNull(x);}catch(NullPointerException e){x.n++;}".into(),
        203 => "com.google.common.base.Preconditions.checkNotNull(field,x);x.n++;".into(),
        204 => "maybeField=new Box();com.google.common.base.Preconditions.checkNotNull(maybeField);clear();maybeField.n++;".into(),
        205 => "class Preconditions{static void checkNotNull(@Nullable Box b){}}Preconditions.checkNotNull(x);x.n++;".into(),
        206 => "com.google.common.base.Verify.verifyNotNull(field);x.n++;".into(),
        207 => "class K{void both(@Both.Nullable Box b,Box c){b.n++;}}new K().both(x,field);".into(),
        // Wrong assertions.
        208 => "assert x!=null;x.n++;".into(),
        209 => "Box y=new Box();assert y!=null&&x!=null;x.n++;".into(),
        210 => "assert x instanceof Box;x.n++;".into(),
        211 => "maybeField=x;assert maybeField!=null;maybeField.n++;".into(),
        212 => "sure(x);x.n++;".into(),
        213 => "Sure.sure(x);x.n++;".into(),
        214 => "Shelf s=new Shelf();assert s.kept!=null;s.kept.n++;".into(),
        215 => "Box y=x;if(y==null){assert false;}y.n++;".into(),
        216 => "Box y=x;assert y!=null:\"y\";Runnable r=()->y.n++;r.run();".into(),
        // Plain getters, chains and overrides.
        217 => "CellHolder l=new CellHolder();Cell c=new Cell();c.drop();if(l.cell().v()!=null){l.replace(c);l.cell().v().n++;}".into(),
        218 => "CellHolder l=new CellHolder();Cell c=l.cell();if(l.cell().v()!=null){c.drop();l.cell().v().n++;}".into(),
        219 => "Left left=new Left();Right y=new Right();Seen s=y;if(s.v()!=null){y.right=null;s.v().n++;}".into(),
        220 => "Left left=new Left();Right y=new Right();Seen s=y;if(s.v()!=null){y.erase();s.v().n++;}".into(),
        221 => "Left left=new Left();Right y=new Right();Seen s=left;if(s.v()!=null){left.left=null;s.v().n++;}".into(),
        222 => "Cell c=new Cell();c.drop();c.raw();c.v().n++;".into(),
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
        "import org.jspecify.annotations.*;\n@NullMarked public class Main {{\n static class Box {{int n; void touch() {{n++;}}}}\n @NullUnmarked static Box unknown(){{return null;}} static @Nullable Box[] elements=new Box[0]; static class MutableHolder {{@Nullable Box value=new Box();}} static MutableHolder alias(MutableHolder h){{return h;}} static class Holder {{ final @Nullable Box value; Holder(@Nullable Box x){{value=x;}} }}\n static class Flags {{volatile boolean busy;boolean ok,raw;static boolean shared;void set(){{ok=true;}}static void setShared(){{shared=true;}}}} static Flags same(Flags f){{return f;}} {CALLED} static boolean has(@Nullable Box x){{return x!=null;}} static boolean isMissing(@Nullable Box x){{if(x==null)return true;return false;}}\n static abstract class Initing {{Initing(){{init();}} abstract void init();}} static class Parent {{static int n; static void touch(){{}} static {{Thread t=new Thread(new Runner(new Child()));t.start();while(!ready)Thread.onSpinWait();maybeField=null;n=1;}}}} static class Child extends Parent {{void go(){{maybeField=new Box();ready=true;int k=Parent.n;maybeField.n++;}}}} static class Runner implements Runnable {{final Child child;Runner(Child c){{child=c;}} public void run(){{child.go();}}}} interface Uses {{int n=Initializer.init();}} static class Impl implements Uses {{void go(){{maybeField=new Box();if(maybeField!=null){{int k=Uses.n;maybeField.n++;}}}}}}\n static void log(@Nullable Box x){{}} static void early(@Nullable Box x){{if(x==null)return;x.n++;}}\n static class Boom extends RuntimeException {{}}\n static Box field=new Box();\n static @Nullable Box maybeField;\n static final Object lock=new Object(); static volatile boolean ready,release; static void clearAndThrow(){{maybeField=null;throw new Boom();}} static class Initializer {{Initializer(){{}} Initializer(int value){{}} static int n=init(); static int init(){{clear();return 1;}} static void run(){{}}}} static void clear() {{maybeField=null;}}\n static boolean yes() {{return true;}}\n static void take(Box x) {{x.n++;}}\n static Box result(@Nullable Box x) {{return x;}}\n static {nullable}Box source() {{return {value};}}\n public static void main(String[] args) {{ {nullable}Box x=source(); {body} }}\n}}\n"
    )
}

/// Every dereference is guarded, including uses through copies and inside captures.
pub fn generate_safe(seed: u64) -> String {
    let mut rng = Rng::new(seed);
    let mut body = String::from("int n=0;");
    for index in 0..(2 + rng.below(8)) {
        let use_ = match rng.below(87) {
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
            51 => "{Rec r=new Rec(x,null);if(r.v()!=null)n+=r.v().length();}",
            52 => {
                "{Rec r=new Rec(null,new Rec(x,null));if(r.next()!=null&&r.next().v()!=null)n+=r.next().v().length();}"
            }
            53 => "{Rec r=new Rec(x,new Rec(x,null));while(r.next()!=null){r=r.next();}n+=1;}",
            54 => "{Rec r=new Rec(x,null);n+=(r.v()!=null?r.v():\"\").length();}",
            55 => "{Named h=new Named(x);if(h.v()!=null){quiet(n);n+=h.v().length();}}",
            56 => {
                "{Mutable h=new Mutable(null);if(h.value==null)h.value=\"x\".repeat(2);n+=h.value.length();}"
            }
            57 => "{Mutable h=new Mutable(x);if(h.value!=null){quiet(n);n+=h.value.length();}}",
            58 => {
                "{Mutable h=new Mutable(x);if(h.value!=null){h.clearOther();n+=h.value.length();}}"
            }
            59 => {
                "{Mutable h=new Mutable(x);if(h.value!=null){ping(3);new Sound().act();n+=h.value.length();}}"
            }
            60 => {
                "{Mutable h=new Mutable(x);h.value=\"a\";System.out.print(\"\");n+=h.value.length();}"
            }
            61 => {
                "{Mutable h=new Mutable(x);if(h.value==null)return n;java.util.Objects.requireNonNull(h.value);quiet(n);n+=h.value.length();}"
            }
            62 => "{Flags.text=x;if(Flags.text!=null){quiet(n);n+=Flags.text.length();}}",
            // A read of a collection that the method asked first.
            63 => {
                "{String key=\"k\";names.put(key,\"v\");if(names.containsKey(key)){quiet(n);n+=names.get(key).length();}}"
            }
            64 => {
                "{String key=\"q\";if(!names.containsKey(key))return n;n+=names.get(key).length();}"
            }
            65 => "{String key=\"p\";names.putIfAbsent(key,\"v\");n+=names.get(key).length();}",
            66 => "{for(String key:names.keySet()){n+=names.get(key).length();}}",
            67 => "{todo.add(\"t\");while(!todo.isEmpty())n+=todo.poll().length();}",
            68 => "{if(!todo.isEmpty()){quiet(n);n+=todo.peek().length();}}",
            // More accessors than the check has room to remember leave a field its room.
            69 => {
                "{Nine m=new Nine(\"a\",\"b\",\"c\",\"d\",\"e\",\"f\",\"g\",\"h\",\"i\");int t=m.a().length()+m.b().length()+m.c().length()+m.d().length()+m.e().length()+m.f().length()+m.g().length()+m.h().length()+m.i().length();Mutable h=new Mutable(x);if(h.value!=null)n+=h.value.length()+t;}"
            }
            // One walk after another.
            70 => {
                "{for(String key:names.keySet()){n+=names.get(key).length();}for(String key:more.keySet()){n+=more.get(key).length();}}"
            }
            // Calls that store to a field only what can't be null.
            71 => {
                "{Mutable h=new Mutable(\"a\");if(h.value!=null){h.renew();n+=h.value.length();}}"
            }
            72 => {
                "{Thread t=new Thread(()->Lazy.get().length());t.start();n+=Lazy.get().length()+Lazy.plain().length();}"
            }
            73 => {
                "{Mutable h=new Mutable(\"a\");h.other=\"b\";if(h.value!=null&&h.other!=null){h.swap();n+=h.value.length()+h.other.length();}}"
            }
            74 => {
                "{Mutable h=new Mutable(\"a\");if(h.value!=null){remake(h);n+=h.value.length();}}"
            }
            // What a true `assert` says, Guava's tests, another library's `@Nullable`, and
            // generated code, which nothing is reported in.
            75 => "{String y=initial(true);assert y!=null;n+=y.length();}",
            76 => "{String y=initial(true);assert y!=null&&y.length()>0:\"y\";n+=y.length();}",
            77 => "{String y=initial(true);assert y instanceof String;n+=y.length();}",
            78 => {
                "{String y=initial(true);n+=com.google.common.base.Preconditions.checkNotNull(y).length();}"
            }
            79 => {
                "{String y=initial(true);com.google.common.base.Preconditions.checkNotNull(y,\"m\");n+=y.length();}"
            }
            80 => {
                "{String y=com.google.common.base.Verify.verifyNotNull(initial(true),\"%s\",n);n+=y.length();}"
            }
            81 => "{String y=other(true);if(y!=null)n+=y.length();}",
            82 => "{n+=new Made().length();}",
            83 => {
                "{String key=\"a\";names.put(key,\"v\");assert names.containsKey(key);n+=names.get(key).length();}"
            }
            84 => "{Mutable h=new Mutable(\"a\");assert h.value!=null;n+=h.value.length();}",
            85 => "{kept(x);if(x!=null)n+=x.length();}",
            86 => "{n+=Made.text().length();}",
            _ => "{String y=x;Runnable r=()->{if(y!=null)x.length();};r.run();}",
        };
        body.push_str(&format!("{{int k{index}={index};{use_}}}"));
    }
    body.push_str(match seed % 3 {
        0 => "{Mutable h=new Mutable(x);if(h.get()!=null){h.clearOther();n+=h.get().length();}}",
        1 => "{Mutable h=new Mutable(x);if(h.get()!=null){h.renew();n+=h.get().length();}}",
        _ => "{Mutable h=new Mutable(x);if(h.get()!=null)n+=h.value.length();}",
    });
    let static_present = if seed.is_multiple_of(2) {
        "true"
    } else {
        "false"
    };
    format!(
        "import org.jspecify.annotations.*; @NullMarked public class Main {{ static final java.util.Map<String,String> names=new java.util.HashMap<>(); static final java.util.Deque<String> todo=new java.util.ArrayDeque<>(); static final java.util.Map<String,String> more=new java.util.HashMap<>(); record Nine(String a,String b,String c,String d,String e,String f,String g,String h,String i) {{}} static class Other {{ @java.lang.annotation.Target({{java.lang.annotation.ElementType.METHOD,java.lang.annotation.ElementType.PARAMETER}}) @interface Nullable {{}} @interface Generated {{}} }} static @Other.Nullable String other(boolean present){{return present?\"a\":null;}} static void kept(@Other.Nullable String x){{}} @Other.Generated static class Made {{ int length(){{String y=initial(true);return y.length();}} static String text(){{String y=initial(true);return y;}} }} static final @Nullable String SV=initial({static_present}); static @Nullable String initial(boolean present){{return present?\"a\":null;}} static boolean absent(@Nullable String x){{return x==null;}} static class Base {{static int n=1;}} static final class Derived extends Base {{@Nullable String value;Derived(@Nullable String x){{value=x;}} int read(){{if(value!=null){{int k=Base.n;return value.length();}}return 0;}} int anon(@Nullable String x){{boolean ok=x!=null;int[] out={{0}};Runnable r=new Runnable(){{public void run(){{if(ok&&value!=null)out[0]=x.length();}}}};r.run();return out[0];}}}} static final class Flags {{volatile boolean seen;boolean ok;static boolean shared;static @Nullable String text;boolean yes(){{return true;}}}} record Rec(@Nullable String v,@Nullable Rec next){{}} static final class Named {{final @Nullable String v;Named(@Nullable String v){{this.v=v;}} @Nullable String v(){{return v;}}}} static int quiet(int n){{return n>0?quiet(n-1):0;}} static void ping(int n){{if(n>0)pong(n-1);}} static void pong(int n){{ping(n-1);}} static class Quiet {{void act(){{}}}} static final class Sound extends Quiet {{@Override void act(){{quiet(1);}}}} static final class Lazy {{private static volatile @Nullable String cached;private static @Nullable String other;static String get(){{if(cached==null)synchronized(Lazy.class){{if(cached==null)cached=\"a\";}}return cached;}} static String plain(){{if(other==null)other=\"b\";Thread.yield();return other;}}}} @NullUnmarked static void remake(Mutable h){{h.value=new String(\"r\");}} static final class Mutable {{@Nullable String get(){{return value;}} void renew(){{value=\"b\";}} void swap(){{if(value!=null&&other!=null){{String t=value;value=other;other=t;}}}} void clearOther(){{other=null;}} @Nullable String value; @Nullable String other;@Nullable String[] items=new String[0];Mutable(@Nullable String x){{value=x;}}String lazy(){{if(value==null)synchronized(this){{if(value==null)value=\"a\";}}return value;}} synchronized String locked(){{if(value==null)value=\"a\";return value;}}}} static final class Holder {{final @Nullable String value;Holder(@Nullable String x){{value=x;}} int length(){{if(value==null)return 0;return value.length();}} final boolean present(@Nullable String x){{return x!=null;}} private void ensure(@Nullable String x){{if(x==null)throw new IllegalArgumentException();}} int consume(@Nullable String x){{ensure(x);return x.length();}} }} static boolean has(@Nullable String x){{return x!=null;}} static void check(@Nullable String x){{if(x==null)throw new IllegalArgumentException();}} static void state(boolean b){{if(!b)throw new IllegalArgumentException();}} static int f(@Nullable String x){{{body}return n;}} public static void main(String[] args){{System.out.println(f(null)+f(\"a\")+f(\"abc\"));}} }}"
    )
}
