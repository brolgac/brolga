import java.text.*;
import java.util.*;
import java.util.function.Supplier;
public class Update819 {
 static void show(String label,Supplier<Object> op){
  try{System.out.println(label+"="+op.get());}catch(RuntimeException e){System.out.println(label+"="+e.getClass().getName());}
 }
 static String read(Format f,String s){
  ParsePosition p=new ParsePosition(1);
  Object v=f.parseObject("_"+s,p);
  return (v instanceof Date ? Long.toString(((Date)v).getTime()) : String.valueOf(v))+"/"+p.getIndex()+"/"+p.getErrorIndex();
 }
 static String iter(SimpleDateFormat f,Object d){
  AttributedCharacterIterator i=f.formatToCharacterIterator(d);
  StringBuilder b=new StringBuilder();
  for(char c=i.first();c!=AttributedCharacterIterator.DONE;c=i.next())b.append(c);
  return b.toString();
 }
 public static void main(String[] args){
  Locale.setDefault(Locale.US);
  TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
  for(String tag:new String[]{"en-US","en-Latn-US","en-Dsrt-US","en-Cyrl","und","und-Dsrt","en-Dsrt-GB", "null"}){
   Locale l=tag.equals("null")?null:Locale.forLanguageTag(tag);
   show(tag+" code",()->Currency.getInstance(l));
   for(String code:new String[]{"USD","XXX"})show(tag+code,()->Currency.getInstance(code).getSymbol(l));
   show(tag+" factory",()->NumberFormat.getCurrencyInstance(l).format(-0.0));
   if(l==null||tag.endsWith("GB"))continue;
   DecimalFormat f=(DecimalFormat)NumberFormat.getCurrencyInstance(l);
   f.setCurrency(Currency.getInstance("USD"));
   for(String pat:new String[]{"factory","¤0.00","¤¤0","0¤","¤0;(¤0)"}){
    if(!pat.equals("factory"))f.applyPattern(pat);
    for(String s:new String[]{f.format(12),f.format(-2),f.format(0).replace("0","x"),"US$","-US$ x","USDx","(US$x)",""})
     show(tag+" "+pat+" "+s,()->read(f,s));
   }
  }
  String id="America/Los_Angeles";
  for(String mode:new String[]{"root","caller","empty","null","absent","stock","script"}){
   DateFormatSymbols a=new DateFormatSymbols(mode.equals("root")||mode.equals("caller")?Locale.ROOT:mode.equals("script")?Locale.forLanguageTag("en-Cyrl-US"):Locale.US);
   if(mode.equals("absent"))a.setZoneStrings(new String[0][]);
   if(mode.equals("caller")||mode.equals("empty")||mode.equals("null"))
    a.setZoneStrings(new String[][]{{id,"Pacific", mode.equals("empty")?"":mode.equals("null")?null:"PS","Summer","PD"}});
   SimpleDateFormat f=new SimpleDateFormat("z",a);
   for(String zone:new String[]{id,"GMT+05:45","GMT-00:30"}){
    f.setTimeZone(TimeZone.getTimeZone(zone));
    for(Date d:new Date[]{new Date(0),new Date(1719792000000L),null}){
     String k=mode+" "+zone+" "+(d==null?"null":d.getTime());
     show(k+" fmt",()->f.format(d,new StringBuffer("!"),new FieldPosition(17)));
     show(k+" iter",()->iter(f,d));
    }
   }
   show(mode+" invalid",()->iter(f,"bad"));
   for(String s:new String[]{"PS","pd","Pacific","PST","GMT+23:59","GMT-24:00"," GMT","+2359","-0000","bogus",""}){
    f.setTimeZone(TimeZone.getTimeZone(id));
    show(mode+" parse "+s,()->read(f,s)+"/"+f.getTimeZone().getID());
   }
   if(mode.equals("caller")){
    f.applyPattern("yyyy-MM-dd z");
    for(String s:new String[]{"2024-07-01 PS","2024-01-01 PD"}){
     Date d=f.parse(s,new ParsePosition(0));
     show(s+" direct",()->f.format(d));
     Date next=f.parse(s,new ParsePosition(0));
     Date copy=next;
     show(s+" iterator",()->iter(f,copy));
    }
   }
  }
 }
}
