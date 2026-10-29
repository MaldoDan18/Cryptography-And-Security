import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Scanner;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class ChatNode {
    private final Socket socket;
    private final String role;
    private BufferedReader in;
    private PrintWriter out;
    private volatile boolean cryptoEnabled = false;
    private volatile Thread songThread;
    private SecretKeySpec aesKey;

    public ChatNode(Socket socket, String role) {
        this.socket = socket;
        this.role = role;
    }

    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            // X25519 key agreement runs at connection setup. This is not authenticated:
            // a real deployment needs peer authentication to prevent MITM attacks.
            establishSharedKey();

            System.out.println("\nConexión lista. Comandos:");
            System.out.println("  /crypto on   activar cifrado para los mensajes siguientes");
            System.out.println("  /crypto off  enviar mensajes siguientes en texto plano");
            System.out.println("  /song        enviar la canción línea por línea (demo)");
            System.out.println("  /stop-song   detener el envío automático");
            System.out.println("  /exit        salir");
            System.out.println("Nota: cada mensaje indica PLAIN o ENCRYPTED en la recepción.\n");

            Thread receiver = new Thread(this::receiveLoop, "receiver");
            receiver.setDaemon(true);
            receiver.start();

            Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
            while (!socket.isClosed() && scanner.hasNextLine()) {
                String message = scanner.nextLine();
                if (message.equalsIgnoreCase("/exit")) {
                    stopSong();
                    out.println("SYS:EXIT");
                    break;
                } else if (message.equalsIgnoreCase("/crypto on")) {
                    cryptoEnabled = true;
                    System.out.println("[Sistema] Cifrado activado para tus mensajes salientes.");
                } else if (message.equalsIgnoreCase("/crypto off")) {
                    cryptoEnabled = false;
                    System.out.println("[Sistema] Cifrado desactivado para tus mensajes salientes.");
                } else if (message.equalsIgnoreCase("/song")) {
                    startSong();
                } else if (message.equalsIgnoreCase("/stop-song")) {
                    stopSong();
                } else if (!message.isEmpty()) {
                    sendMessage(message);
                }
            }
        } catch (Exception e) {
            System.err.println("Error en " + role + ": " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
            stopSong();
        }
    }

    private void establishSharedKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("X25519");
        KeyPair localPair = generator.generateKeyPair();
        String localPublic = Base64.getEncoder().encodeToString(localPair.getPublic().getEncoded());

        // Both peers send their public key first, then read the peer's key.
        out.println("KEY:" + localPublic);
        String peerLine = in.readLine();
        if (peerLine == null || !peerLine.startsWith("KEY:")) {
            throw new IOException("No se recibió una clave pública válida.");
        }
        byte[] peerBytes = Base64.getDecoder().decode(peerLine.substring(4));
        PublicKey peerPublic = KeyFactory.getInstance("X25519")
                .generatePublic(new X509EncodedKeySpec(peerBytes));

        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(localPair.getPrivate());
        agreement.doPhase(peerPublic, true);
        byte[] sharedSecret = agreement.generateSecret();

        // Demo-only KDF: SHA-256(shared secret). For a production protocol, use HKDF.
        byte[] derived = MessageDigest.getInstance("SHA-256").digest(sharedSecret);
        aesKey = new SecretKeySpec(derived, "AES");

        System.out.println("[Crypto] Clave pública local enviada.");
        System.out.println("[Crypto] Secreto compartido calculado localmente; no se transmite.");
        System.out.println("[Crypto] Ambos extremos deberían derivar la misma clave.");
    }

    private void sendMessage(String plaintext) {
        try {
            if (cryptoEnabled) {
                byte[] nonce = new byte[12];
                SecureRandom.getInstanceStrong().nextBytes(nonce);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(128, nonce));
                byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
                byte[] packet = new byte[nonce.length + ciphertext.length];
                System.arraycopy(nonce, 0, packet, 0, nonce.length);
                System.arraycopy(ciphertext, 0, packet, nonce.length, ciphertext.length);
                out.println("E:" + Base64.getEncoder().encodeToString(packet));
                System.out.println("[Enviado - " + now() + "] [Cifrado localmente] " + plaintext);
            } else {
                out.println("P:" + Base64.getEncoder().encodeToString(plaintext.getBytes(StandardCharsets.UTF_8)));
                System.out.println("[Enviado - " + now() + "] [Texto plano] " + plaintext);
            }
        } catch (Exception e) {
            System.err.println("No se pudo enviar el mensaje: " + e.getMessage());
        }
    }

    private void receiveLoop() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals("SYS:EXIT")) {
                    System.out.println("[Sistema] El otro extremo cerró la conexión.");
                    break;
                }
                if (line.startsWith("P:")) {
                    String plaintext = new String(Base64.getDecoder().decode(line.substring(2)), StandardCharsets.UTF_8);
                    System.out.println("[Recibido - " + now() + "] [Texto plano] : " + plaintext);
                } else if (line.startsWith("E:")) {
                    try {
                        byte[] packet = Base64.getDecoder().decode(line.substring(2));
                        if (packet.length < 13) throw new IllegalArgumentException("paquete cifrado demasiado corto");
                        byte[] nonce = new byte[12];
                        byte[] ciphertext = new byte[packet.length - 12];
                        System.arraycopy(packet, 0, nonce, 0, 12);
                        System.arraycopy(packet, 12, ciphertext, 0, ciphertext.length);
                        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                        cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(128, nonce));
                        String plaintext = new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
                        System.out.println("[Recibido - " + now() + "] [Cifrado recibido] " + line.substring(2));
                        System.out.println("[Descifrado local - " + now() + "] : " + plaintext);
                    } catch (Exception ex) {
                        System.out.println("[Recibido - " + now() + "] No se pudo autenticar/descifrar el mensaje.");
                    }
                } else {
                    System.out.println("[Sistema] Paquete desconocido recibido.");
                }
            }
        } catch (IOException e) {
            if (!socket.isClosed()) System.err.println("Conexión cerrada: " + e.getMessage());
        }
    }

    private void startSong() {
        if (songThread != null && songThread.isAlive()) {
            System.out.println("[Sistema] Ya hay un envío de canción en curso.");
            return;
        }
        songThread = new Thread(() -> {
            try {
                for (String line : Cancion.LINES) {
                    if (Thread.currentThread().isInterrupted()) break;
                    sendMessage(line);
                    Thread.sleep(1400);
                }
                System.out.println("[Sistema] Envío de canción terminado o detenido.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.out.println("[Sistema] Envío automático interrumpido.");
            }
        }, "song-sender");
        songThread.start();
    }

    private void stopSong() {
        Thread current = songThread;
        if (current != null && current.isAlive()) current.interrupt();
    }

    private static String now() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
    }
}
