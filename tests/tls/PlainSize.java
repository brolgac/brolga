import java.net.Socket;
public class PlainSize {
    public static void main(String[] args) throws Exception {
        try(var socket=new Socket("localhost",443)) {
            socket.getOutputStream().write(42);
            System.out.println(socket.getInputStream().read());
        }
    }
}
