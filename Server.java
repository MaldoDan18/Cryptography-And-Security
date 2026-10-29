import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

public class Server {
    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5000;
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Server listening on port " + port + "...");
            System.out.println("Waiting for a connection...");
            try (Socket socket = serverSocket.accept()) {
                System.out.println("Client connected from " + socket.getRemoteSocketAddress());
                ChatNode chat = new ChatNode(socket, "SERVER");
                chat.run();
            }
        }
    }
}
