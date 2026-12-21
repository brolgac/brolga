import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.util.Arrays;

public class DigestState {
    static void show(Exception e) {
        String message = e.getMessage();
        if (e instanceof NullPointerException && message != null && message.startsWith("Cannot ")) {
            System.out.println(e.getClass().getName());
        } else {
            System.out.println(e);
        }
    }

    public static void main(String[] args) throws Exception {
        var md = MessageDigest.getInstance("SHA-256");
        byte[] data = {1,2,3};
        byte[] out = new byte[33];
        for (int[] r : new int[][]{{0,2},{3,0},{-1,1},{1,-1},{2,2},{1,2}}) {
            try { md.update(data,r[0],r[1]); } catch(Exception e) { show(e); }
            System.out.println(Arrays.toString(md.digest()));
        }
        for (int[] r : new int[][]{{1,32},{0,31},{-1,32},{2,32},{0,32}}) {
            md.update(data);
            try { System.out.println(md.digest(out,r[0],r[1])+" "+Arrays.toString(out)); } catch(Exception e) { show(e); }
            System.out.println(Arrays.toString(md.digest()));
        }
        var w = new DigestOutputStream(new FileOutputStream("data"),md);
        for (var m : new MessageDigest[]{md,null,md}) {
            w.setMessageDigest(m);
            for(int n : new int[]{2,0,4,1}) {
                try { w.write(data,0,n); } catch(Exception e) { show(e); }
            }
            System.out.println(Arrays.toString(md.digest()));
        }
        w.close();
        w.setMessageDigest(md);
        try { w.write(data,0,1); } catch(Exception e) { show(e); }
        var in = new DigestInputStream(new FileInputStream("data"),md);
        for (var m : new MessageDigest[]{md,null,md}) {
            in.setMessageDigest(m);
            for(int n : new int[]{2,0,4,1}) {
                try { System.out.println(in.read(data,0,n)); } catch(Exception e) { show(e); }
            }
            System.out.println(Arrays.toString(md.digest()));
        }
        in.close();
        in.setMessageDigest(null);
        try { System.out.println(in.read(data,0,1)); } catch(Exception e) { show(e); }
    }
}
