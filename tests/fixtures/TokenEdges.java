import java.io.StreamTokenizer;
import java.io.StringReader;

public class TokenEdges {
    static void next(StreamTokenizer t) {
        try { System.out.println(t.nextToken()+" "+t.sval+" "+t.lineno()); } catch(Exception e) { System.out.println(e); }
    }
    public static void main(String[] args) {
        int[][] bounds = {{254,254},{255,255},{256,256},{257,257},{258,258},
                {254,258},{-2,0},{-2,256},{256,-2},{258,254},{-2,-1}};
        for (String method : new String[]{"ordinary", "word", "space"}) {
            for (int[] range : bounds) {
                var probe = new StreamTokenizer(new StringReader("\u00fe\u00ff\u0100"));
                try {
                    switch (method) {
                        case "ordinary" -> probe.ordinaryChars(range[0], range[1]);
                        case "word" -> probe.wordChars(range[0], range[1]);
                        default -> probe.whitespaceChars(range[0], range[1]);
                    }
                    System.out.print(method + " " + range[0] + " " + range[1]);
                    for (int i = 0; i < 4; i++) {
                        int token = probe.nextToken();
                        System.out.print(" " + token + ":" + probe.sval);
                        if (token == StreamTokenizer.TT_EOF) break;
                    }
                    System.out.println();
                } catch (Exception e) {
                    System.out.println(method + " " + range[0] + " " + range[1] + " " + e);
                }
            }
        }
        var reader = new StringReader("ab\u00ff\u0100\r\n-1.5 xyz");
        var t = new StreamTokenizer(reader);
        t.pushBack();
        next(t);
        t.pushBack();
        t.pushBack();
        next(t);
        for (int[] r : new int[][]{{97,122},{-1,0},{255,255},{256,256},{255,257},{9,1},{254,256},{65,90}}) {
            try { t.ordinaryChars(r[0],r[1]); } catch(Exception e) { System.out.println("ordinary "+e); }
            try { t.wordChars(r[0],r[1]); } catch(Exception e) { System.out.println("word "+e); }
            try { t.whitespaceChars(r[0],r[1]); } catch(Exception e) { System.out.println("space "+e); }
        }
        for (int i=0;i<7;i++) next(t);
        t.pushBack();
        next(t);
        reader.close();
        next(t);
        next(t);
        var empty = new StringReader("");
        var u = new StreamTokenizer(empty);
        empty.close();
        next(u);
        u.pushBack();
        next(u);
        next(u);
    }
}
