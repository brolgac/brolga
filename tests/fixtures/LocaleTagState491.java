import java.util.Locale;

public class LocaleTagState491 {
 static String s(Locale l){return l.toLanguageTag()+"|"+l+"|"+l.hashCode()+"|"+l.getExtension('X')+"|"+l.getExtension('Z')+"|"+l.getUnicodeLocaleType("Ca")+"|"+l.getVariant();}
 static void copy(String id,Locale l){
   System.out.println(id+" "+s(l));
   try{
    Locale c=(Locale)l.clone();
    var b=new Locale.Builder().setExtension('q',"xy").setLocale(c);
    var d=b.build();
    b.setUnicodeLocaleKeyword("NU","Foo_BaR").setExtension('A',"cd").addUnicodeLocaleAttribute("xyz");
    System.out.println(id+" copy "+s(d)+" "+l.equals(d)+" "+s(b.build())+" "+s(c)+" "+l.equals(c));
   }catch(Exception e){System.out.println(id+" copy "+e);}
 }
 public static void main(String[] a) throws Exception {
  for(int i=0;i<32;i++)copy("mask"+i,new Locale.Builder().setLanguage((i&1)>0?"en":"").setScript((i&2)>0?"Latn":"").setRegion((i&4)>0?"US":"").setVariant((i&8)>0?"POSIX":"").setExtension('a',(i&16)>0?"xy":"").build());
  for(String t:new String[]{"en-A","en-A-0-xy","en-A-İİ","en-a-abcdefghi","en-x-İ","en-a-xy-0-foo","en-x-0-foo","EN-u-Ca-Foo_Bar","en-a-xy-A-ab-b-cd","EN-z-Ab-X-hi","en-x-lvariant-Ab","x-lvariant-abc","en-X-Foo-lvariant-Ab","UND-A-XY","en-u-ca-abc-nu-xyz","en-a-xy-b-zz-x-q","en-x-abc-","en-a-KK","en-K-xyz","en-u-CA-foo-ca-bar","en-u-00-abc-0-foo","en-U-ca-abc-CA-def-Z-ab-X-foo","en-a-xy-x-lvariant-1234"}){
   copy("tag "+t,Locale.forLanguageTag(t));
   try{copy("strict "+t,new Locale.Builder().setLanguageTag(t).build());}catch(Exception e){System.out.println("strict "+t+" "+e);}
  }
  for(String v:new String[]{"Foo_BaR","foo_BAR-baz","foo-bar_baz","abcdefgh_abcdefgh","foo__bar","foo_B","ab_İ","abK","ßßß","abc_","",null,"abc","lvariant-Ab","Ca_foo_Bar","ab--cd","foo_123456789"}){
    for(char k:new char[]{'A','U','X','Z','0','İ','K','ß'}){
     String id="ext "+k+" "+v;
     try{copy(id,new Locale.Builder().setLanguage("en").setExtension(k,v).build());}catch(Exception e){System.out.println(id+" "+e);}
    }
    for(String key:new String[]{"Ca","0A","İA","Ka","ß",""}){
     String id="kw "+key+" "+v;
     try{var l=new Locale.Builder().setLanguage("en").setUnicodeLocaleKeyword(key,v).build();copy(id,l);}catch(Exception e){System.out.println(id+" "+e);}
     try{System.out.println("get "+key+" "+Locale.US.getUnicodeLocaleType(key));}catch(Exception e){System.out.println("get "+key+" "+e);}
    }
  }
 }
}
