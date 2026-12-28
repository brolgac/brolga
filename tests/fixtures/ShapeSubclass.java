// A class of the program's own, named like a lambda class, with a subclass that overrides it.
import java.util.*;
public class ShapeSubclass {
 static class Fake$$Lambda$Base implements Comparator<Integer> {
  final Comparator<Integer> capture;
  Fake$$Lambda$Base(Comparator<Integer> c) { try { capture=c; if(c==null)throw new IllegalArgumentException(); } catch(RuntimeException e) { throw e; } }
  public int compare(Integer a,Integer b) { return capture.compare(a,b); }
 }
 static class Child extends Fake$$Lambda$Base {
  Child(Comparator<Integer> c) { super(c); }
  public int compare(Integer a,Integer b) { return -capture.compare(a,b); }
 }
 static void sort(Comparator<Integer> c) {
  Integer[] a={3,1,2}; Arrays.sort(a,c); System.out.println(Arrays.toString(a));
 }
 public static void main(String[] args) {
  Comparator<Integer> c=(a,b)->Integer.compare(a,b);
  sort(new Fake$$Lambda$Base(c));
  sort(new Child(c));
 }
}
