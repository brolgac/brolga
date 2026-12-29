import java.io.InputStream;
import java.io.OutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/** Measurements use the same Java bytes; all downloaded/uploaded payload bytes are checked. */
@SuppressWarnings("restricted")
public class TlsBenchmark {
    static long memory() throws Throwable {
        String name = System.getenv("TLS_MEMORY_LIBRARY");
        if (name == null) return 0;
        try (Arena arena = Arena.ofConfined()) {
            MethodHandle count = Linker.nativeLinker().downcallHandle(
                    SymbolLookup.libraryLookup(name,arena).find("tls_openssl_live").orElseThrow(),
                    FunctionDescriptor.of(JAVA_LONG));
            return (long) count.invokeExact();
        }
    }
    static long heap() {
        System.gc();
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }
    static SSLSocket open(int port) throws Exception {
        SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket("localhost",port);
        socket.setTcpNoDelay(true); socket.startHandshake(); return socket;
    }
    static String line(InputStream input) throws Exception {
        StringBuilder text = new StringBuilder();
        int c;
        while ((c=input.read()) != '\n') {
            if (c == -1) throw new AssertionError("early HTTP EOF");
            if (c != '\r') text.append((char)c);
        }
        return text.toString();
    }
    static void request(SSLSocket socket,String path,int upload,byte[] buffer) throws Exception {
        OutputStream out=socket.getOutputStream(); InputStream in=socket.getInputStream();
        String header=(upload == 0 ? "GET " : "POST ")+path+" HTTP/1.1\r\nHost: localhost\r\nContent-Length: "+upload+"\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        int remaining=upload;
        while (remaining != 0) { int n=Math.min(remaining,buffer.length); out.write(buffer,0,n); remaining-=n; }
        if (!line(in).equals("HTTP/1.1 200 OK")) throw new AssertionError("HTTP status");
        String row; int length=-1;
        while (!(row=line(in)).isEmpty()) {
            if (row.startsWith("Content-Length: ")) length=Integer.parseInt(row.substring(16));
        }
        if (length != (path.equals("/down")?100_000_000:64)) throw new AssertionError("HTTP length");
        remaining=length;
        while (remaining != 0) {
            int n=in.read(buffer,0,Math.min(remaining,buffer.length));
            if (n <= 0) throw new AssertionError("truncated HTTP body");
            for (int i=0;i<n;i++) if (buffer[i] != 42) throw new AssertionError("corrupt download");
            remaining-=n;
        }
    }
    public static void main(String[] args) throws Throwable {
        int port=Integer.parseInt(args[0]);
        long first=0,last=0,firstMemory=0,lastMemory=0;
        for(int i=0;i<100;i++) {
            long before=System.nanoTime();
            try (SSLSocket socket=open(port)) {
                long elapsed=System.nanoTime()-before;
                if(i==0) { first=elapsed; firstMemory=memory();
                    System.out.println("negotiated "+socket.getSession().getProtocol()+" "+socket.getSession().getCipherSuite()); }
                if(i==99) { last=elapsed; lastMemory=memory(); }
            }
        }
        System.out.println("handshake_ns first="+first+" hundredth="+last+" openssl_live_first="+firstMemory+" hundredth="+lastMemory);
        byte[] buffer=new byte[16384]; java.util.Arrays.fill(buffer,(byte)42);
        try(SSLSocket socket=open(port)) {
            for(int i=0;i<100;i++) request(socket,"/small",0,buffer);
            long before=System.nanoTime();
            for(int i=0;i<1000;i++) request(socket,"/small",0,buffer);
            System.out.println("small_1000_ns="+(System.nanoTime()-before));
            before=System.nanoTime(); request(socket,"/down",0,buffer);
            System.out.println("download_100MB_ns="+(System.nanoTime()-before));
            before=System.nanoTime(); request(socket,"/up",100_000_000,buffer);
            System.out.println("upload_100MB_ns="+(System.nanoTime()-before));
        }
        long baseHeap=heap(),baseNative=memory();
        SSLSocket[] sockets=new SSLSocket[1000];
        for(int i=0;i<sockets.length;i++) sockets[i]=open(port);
        long used=heap()-baseHeap, nativeUsed=memory()-baseNative;
        System.out.println("idle_1000_heap_delta="+used+" openssl_delta="+nativeUsed);
        for(SSLSocket socket:sockets) socket.close();
    }
}
