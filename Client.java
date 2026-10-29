import java.io.IOException;
import java.net.Socket;

public class Client {
    public static void main(String[] args) throws IOException {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5000;
        try (Socket socket = new Socket(host, port)) {
            System.out.println("Conectado al servidor " + host + ":" + port);
            ChatNode chat = new ChatNode(socket, "CLIENTE");
            chat.run();
        }
    }
}
