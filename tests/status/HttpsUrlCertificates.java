import java.net.URI;
import javax.net.ssl.HttpsURLConnection;

public class HttpsUrlCertificates {
    public static void main(String[] args) throws Exception {
        var connection = (HttpsURLConnection) URI.create("https://localhost/").toURL()
                .openConnection();
        connection.connect();
        System.out.println(connection.getServerCertificates().length);
    }
}
