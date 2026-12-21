import java.util.*;
import java.text.*;
public class Zone819 {
    public static void main(String[] args) {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        String id="America/Los_Angeles";
        for (String kind : new String[]{"stock","rootSymbols","rootLocale","custom","emptyTable"}) {
            DateFormatSymbols a=new DateFormatSymbols(kind.equals("rootSymbols")?Locale.ROOT:Locale.US);
            if(kind.equals("custom")) a.setZoneStrings(new String[][]{{id,"Pacific","PS","Summer","PD"}});
            if(kind.equals("emptyTable")) a.setZoneStrings(new String[0][]);
            SimpleDateFormat f=kind.equals("rootLocale")?new SimpleDateFormat("z",Locale.ROOT):new SimpleDateFormat("z",a);
            f.setTimeZone(TimeZone.getTimeZone(id));
            try {System.out.println(kind+" "+f.format(new Date(0)));}catch(RuntimeException e){System.out.println(e.getClass().getName());}
            for(String s:new String[]{" GMT"," bogus","bogus","  PS"," +0100"}){
                ParsePosition p=new ParsePosition(0);
                f.setTimeZone(TimeZone.getTimeZone(id));
                try {
                    Date d=f.parse(s,p);
                    System.out.println(kind+" ["+s+"] "+(d==null?"null":d.getTime())+" "+p.getIndex()+" "+p.getErrorIndex());
                }catch(RuntimeException e){System.out.println(kind+" ["+s+"] "+e.getClass().getName());}
            }
        }
    }
}
