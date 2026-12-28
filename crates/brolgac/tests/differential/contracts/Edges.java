import brolga.contract.NoAllocation;
public class Main {
 static volatile Object sink; static int n; static Object nil; static int[] a = {1};
 interface I { Object f(); } static class A implements I { public Object f(){return new Object();} }
 static I i = new A(); static A obj = new A();
 record R(int x) {} static R r = new R(1); enum E { X,Y }
 static class Lazy { static Object x; static { System.out.println("init"); x=new Object(); } }
 static Runnable runner = () -> {sink=new Object();};
 static RuntimeException ex = new RuntimeException();
 @NoAllocation static void nullThrown(){try {throw null;} catch(NullPointerException e){n++;}}
 @NoAllocation static void nullReferenceThrown(){try {throw (RuntimeException)nil;} catch(NullPointerException e){n++;}}
 @NoAllocation static void arrayIndex(){try {n=a[4];}catch(IndexOutOfBoundsException e){n++;}}
 @NoAllocation static void division(){try {n=1/n;}catch(ArithmeticException e){n++;}}
 @NoAllocation static void interfaceCall(){sink=i.f();}
 @NoAllocation static void virtualCall(){sink=obj.f();}
 @NoAllocation static void existingLambda(){runner.run();}
 @NoAllocation static void cachedLambda(){sink=(Runnable)()->{n++;};}
 @NoAllocation static void concat(){sink="n="+n;}
 @NoAllocation static void recordText(){sink=r.toString();}
 @NoAllocation static void enumValues(){sink=E.values();}
 @NoAllocation static void lazyInitializer(){sink=Lazy.x;}
 @NoAllocation static void escapingFinally(){try {throw ex;}finally{sink=new Object();}}
 @NoAllocation static void monitor(){synchronized(a){n++;}}
 @NoAllocation static void numberText(){sink=String.valueOf(n);}
 @NoAllocation static void cloneArray(){sink=a.clone();}
 @NoAllocation static void classObject(){sink=obj.getClass();}
 @NoAllocation static void cast(){try{sink=(String)(Object)a;}catch(ClassCastException e){n++;}}
 @NoAllocation static void nullReceiver(){try{nil.hashCode();}catch(NullPointerException e){n++;}}
 @NoAllocation static void typeSwitch(){switch((Object)r){case R v -> n=v.x();default -> n++;}}
 @NoAllocation static void multiArray(){sink=new int[2][3];}
 @NoAllocation static void caughtExplicit(){try{throw ex;}catch(RuntimeException e){sink=new Object();}}
 @NoAllocation static void recordHash(){n=r.hashCode();}
 @NoAllocation static void escapingNullThrow(){try {throw null;}catch(NullPointerException e){throw ex;}}
 @NoAllocation static void yieldTask(){Thread.yield();}
 static java.lang.invoke.MethodHandle mh;
 static java.lang.invoke.VarHandle vh;
 static { try {
 mh=java.lang.invoke.MethodHandles.lookup().findStatic(Main.class,"alloc",java.lang.invoke.MethodType.methodType(Object.class));
 vh=java.lang.invoke.MethodHandles.lookup().findStaticVarHandle(Main.class,"n",int.class);
 } catch(ReflectiveOperationException e){throw new RuntimeException(e);} }
 static Object alloc(){return new Object();}
 @NoAllocation static void methodHandle() throws Throwable {sink=(Object)mh.invokeExact();}
 @NoAllocation static void varHandleGet(){n=(int)vh.get();}
 @NoAllocation static void varHandleAdd(){n=(int)vh.getAndAdd(1);}
 static class Failing { static int x; static { if(n==0)throw ex; } }
 @NoAllocation static void firstInitializerFailure(){try{n=Failing.x;}catch(ExceptionInInitializerError e){n++;}}
 @NoAllocation static void laterInitializerFailure(){try{n=Failing.x;}catch(NoClassDefFoundError e){n++;}}
 static void recurse(){recurse();}
 @NoAllocation static void stackOverflow(){try{recurse();}catch(StackOverflowError e){n++;}}
 static String missing;
 @NoAllocation static void constructorRefuses(){try{throw new java.util.DuplicateFormatFlagsException(missing);}catch(NullPointerException e){n++;}}
 @NoAllocation static void fillTrace(){ex.fillInStackTrace();}
 static Thread child = new Thread(() -> {sink=new Object();});
 @NoAllocation static void startTask() throws InterruptedException {child.start();child.join();}
 @NoAllocation static synchronized void staticMonitor(){n++;}
 public static void main(String[] args) throws Throwable {n=0;if(args[0].equals("laterInitializerFailure")){try{n=Failing.x;}catch(Throwable e){}}switch(args[0]){
case "nullThrown" -> nullThrown();
case "nullReferenceThrown" -> nullReferenceThrown();
case "arrayIndex" -> arrayIndex();
case "division" -> division();
case "interfaceCall" -> interfaceCall();
case "virtualCall" -> virtualCall();
case "existingLambda" -> existingLambda();
case "cachedLambda" -> cachedLambda();
case "concat" -> concat();
case "recordText" -> recordText();
case "enumValues" -> enumValues();
case "lazyInitializer" -> lazyInitializer();
case "escapingFinally" -> escapingFinally();
case "monitor" -> monitor();
case "numberText" -> numberText();
case "cloneArray" -> cloneArray();
case "classObject" -> classObject();
case "cast" -> cast();
case "nullReceiver" -> nullReceiver();
case "typeSwitch" -> typeSwitch();
case "multiArray" -> multiArray();
case "caughtExplicit" -> caughtExplicit();
case "recordHash" -> recordHash();
case "escapingNullThrow" -> escapingNullThrow();
case "yieldTask" -> yieldTask();
case "methodHandle" -> methodHandle();
case "varHandleGet" -> varHandleGet();
case "varHandleAdd" -> varHandleAdd();
case "firstInitializerFailure" -> firstInitializerFailure();
case "laterInitializerFailure" -> laterInitializerFailure();
case "stackOverflow" -> stackOverflow();
case "fillTrace" -> fillTrace();
case "constructorRefuses" -> constructorRefuses();
case "startTask" -> startTask();
case "staticMonitor" -> staticMonitor();
default -> {} } System.out.println(n); } }
