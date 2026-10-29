import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class Server {
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5000;
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Servidor escuchando en el puerto " + port + "...");
            System.out.println("Esperando una conexión...");
            try (Socket socket = serverSocket.accept()) {
                System.out.println("Cliente conectado desde " + socket.getRemoteSocketAddress());
                ChatNode chat = new ChatNode(socket, "SERVIDOR");
                chat.run();
            }
        }
    }
}
