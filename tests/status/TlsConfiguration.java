import javax.net.ssl.SSLContext;

public class TlsConfiguration {
    public static void main(String[] args) throws Exception {
        System.out.println(SSLContext.getInstance("TLS"));
    }
}
