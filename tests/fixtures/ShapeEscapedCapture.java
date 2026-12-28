// A class of the program's own, named like a lambda class, which lets another thread sort by it
// while its constructor still replaces the field.
import java.util.*;
import java.util.concurrent.CountDownLatch;
public class ShapeEscapedCapture {
 static boolean sawNew;
 static final CountDownLatch seen=new CountDownLatch(1), changed=new CountDownLatch(1);
 static Comparator<Integer> make(int direction) { return (a,b)-> { if(direction==1) { seen.countDown(); try { changed.await(); } catch(InterruptedException e){throw new RuntimeException(e);} } if(direction==-1)sawNew=true; return Integer.compare(a,b); }; }
 static class Fake$$Lambda$Holder implements Comparator<Integer> {
  Comparator<Integer> capture;
  Fake$$Lambda$Holder() throws Exception {
   capture=make(1);
   Thread t=new Thread(()-> {Integer[] a={3,2,1};Arrays.sort(a,this);System.out.println(Arrays.toString(a));});
   t.start(); seen.await(); capture=make(-1); changed.countDown(); t.join();
  }
  public int compare(Integer a,Integer b){return capture.compare(a,b);}
 }
 public static void main(String[] args)throws Exception {new Fake$$Lambda$Holder();System.out.println(sawNew);}
}
