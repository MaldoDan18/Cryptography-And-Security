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
    private volatile boolean noSecretEnabled = false;
    private volatile Thread songThread;
    private SecretKeySpec aesKey;
    private String localPrivateKey;
    private String localPublicKey;
    private String peerPublicKey;
    private String sharedSecret;
    private String derivedKey;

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

            System.out.println("\nConnection ready. Commands:");
            System.out.println("  /crypto on   encrypt subsequent messages");
            System.out.println("  /crypto off  send subsequent messages as plaintext");
            System.out.println("  /nosecret    show local cryptographic calculations");
            System.out.println("  /song        send the song line by line (demo)");
            System.out.println("  Any keyboard input stops song sending");
            System.out.println("  /exit        close the connection");
            System.out.println("Note: each received message indicates PLAIN or ENCRYPTED.\n");

            Thread receiver = new Thread(this::receiveLoop, "receiver");
            receiver.setDaemon(true);
            receiver.start();

            Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);

            while (!socket.isClosed() && scanner.hasNextLine()) {
                String message = scanner.nextLine();
                if (isSongRunning()) {
                    stopSong();
                    continue;
                }
                if (message.equalsIgnoreCase("/exit")) {
                    stopSong();
                    out.println("SYS:EXIT");
                    break;
                } else if (message.equalsIgnoreCase("/crypto on")) {
                    setCryptoEnabled(true, true);
                } else if (message.equalsIgnoreCase("/crypto off")) {
                    setCryptoEnabled(false, true);
                } else if (message.equalsIgnoreCase("/nosecret")) {
                    noSecretEnabled = !noSecretEnabled;
                    System.out.println("[System] Transparent crypto view "
                            + (noSecretEnabled ? "enabled" : "disabled") + ".");
                    if (noSecretEnabled) {
                        printCryptoDetails();
                    }
                } else if (message.equalsIgnoreCase("/song")) {
                    startSong();
                } else if (message.equalsIgnoreCase("/stop-song")
                        || message.equalsIgnoreCase("/stopsong")) {
                    stopSong();
                } else if (!message.isEmpty()) {
                    sendMessage(message);
                }
            }

            scanner.close();
            
        } catch (Exception e) {
            System.err.println("Error in " + role + ": " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
            stopSong();
        }
    }

    private void establishSharedKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("X25519");
        KeyPair localPair = generator.generateKeyPair();
        localPrivateKey = encode(localPair.getPrivate().getEncoded());
        localPublicKey = encode(localPair.getPublic().getEncoded());

        // Both peers send their public key first, then read the peer's key.
        out.println("KEY:" + localPublicKey);
        String peerLine = in.readLine();
        if (peerLine == null || !peerLine.startsWith("KEY:")) {
            throw new IOException("A valid public key was not received.");
        }
        peerPublicKey = peerLine.substring(4);
        byte[] peerBytes = Base64.getDecoder().decode(peerPublicKey);
        PublicKey peerPublic = KeyFactory.getInstance("X25519")
                .generatePublic(new X509EncodedKeySpec(peerBytes));

        KeyAgreement agreement = KeyAgreement.getInstance("X25519");
        agreement.init(localPair.getPrivate());
        agreement.doPhase(peerPublic, true);
        byte[] sharedSecret = agreement.generateSecret();
        this.sharedSecret = encode(sharedSecret);

        // Demo-only KDF: SHA-256(shared secret). For a production protocol, use HKDF.
        byte[] derived = MessageDigest.getInstance("SHA-256").digest(sharedSecret);
        derivedKey = encode(derived);
        aesKey = new SecretKeySpec(derived, "AES");

        System.out.println("[Crypto] Local public key sent.");
        System.out.println("[Crypto] Shared secret calculated locally; it was not transmitted.");
        System.out.println("[Crypto] Both endpoints should derive the same key.");
        if (noSecretEnabled) {
            printCryptoDetails();
        }
    }

    private synchronized void setCryptoEnabled(boolean enabled, boolean notifyPeer) {
        cryptoEnabled = enabled;
        System.out.println("[System] Encryption " + (enabled ? "enabled" : "disabled")
                + " for subsequent outgoing messages.");
        if (enabled && noSecretEnabled) {
            printCryptoDetails();
        }
        if (notifyPeer) {
            out.println("SYS:CRYPTO:" + (enabled ? "ON" : "OFF"));
            System.out.println("[System] The other endpoint was notified.");
        }
    }

    private synchronized void sendMessage(String plaintext) {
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
                System.out.println("[Sent - " + now() + "] [Encrypted locally] " + plaintext);
            } else {
                out.println("P:" + Base64.getEncoder().encodeToString(plaintext.getBytes(StandardCharsets.UTF_8)));
                System.out.println("[Sent - " + now() + "] [Plaintext] " + plaintext);
            }
        } catch (Exception e) {
            System.err.println("Message could not be sent: " + e.getMessage());
        }
    }

    private void receiveLoop() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals("SYS:EXIT")) {
                    System.out.println("[System] The other endpoint closed the connection.");
                    break;
                }
                if (line.equals("SYS:CRYPTO:ON")) {
                    setCryptoEnabled(true, false);
                    System.out.println("[System] The other endpoint enabled encryption.");
                    continue;
                }
                if (line.equals("SYS:CRYPTO:OFF")) {
                    setCryptoEnabled(false, false);
                    System.out.println("[System] The other endpoint disabled encryption.");
                    continue;
                }
                if (line.startsWith("P:")) {
                    String plaintext = new String(Base64.getDecoder().decode(line.substring(2)), StandardCharsets.UTF_8);
                    System.out.println("[Received - " + now() + "] [Plaintext] : " + plaintext);
                } else if (line.startsWith("E:")) {
                    try {
                        byte[] packet = Base64.getDecoder().decode(line.substring(2));
                        if (packet.length < 13) throw new IllegalArgumentException("Encrypted packet is too short.");
                        byte[] nonce = new byte[12];
                        byte[] ciphertext = new byte[packet.length - 12];
                        System.arraycopy(packet, 0, nonce, 0, 12);
                        System.arraycopy(packet, 12, ciphertext, 0, ciphertext.length);
                        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                        cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(128, nonce));
                        String plaintext = new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
                        System.out.println("[Received - " + now() + "] [Encrypted] " + line.substring(2));
                        System.out.println("[Locally decrypted - " + now() + "] : " + plaintext);
                    } catch (Exception ex) {
                        System.out.println("[Received - " + now() + "] Message authentication/decryption failed.");
                    }
                } else {
                    System.out.println("[System] Unknown packet received.");
                }
            }
        } catch (IOException e) {
            if (!socket.isClosed()) System.err.println("Connection closed: " + e.getMessage());
        }
    }

    private void startSong() {
        if (songThread != null && songThread.isAlive()) {
            System.out.println("[System] A song is already being sent.");
            return;
        }
        songThread = new Thread(() -> {
            try {
                for (String line : Cancion.LINES) {
                    if (Thread.currentThread().isInterrupted()) break;
                    sendMessage(line);
                    Thread.sleep(1400);
                }
                System.out.println("[System] Song sending finished or was stopped.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.out.println("[System] Automatic song sending interrupted.");
            }
        }, "song-sender");
        songThread.start();
    }

    private void stopSong() {
        Thread current = songThread;
        if (current != null && current.isAlive()) {
            current.interrupt();
            System.out.println("[System] Stop requested for song sending.");
        }
    }

    private boolean isSongRunning() {
        Thread current = songThread;
        return current != null && current.isAlive();
    }

    private void printCryptoDetails() {
        System.out.println("[Transparent Crypto - " + role + "] Local private key (never transmitted): "
                + localPrivateKey);
        System.out.println("[Transparent Crypto - " + role + "] Local public key sent: "
                + localPublicKey);
        System.out.println("[Transparent Crypto - " + role + "] Peer public key received: "
                + peerPublicKey);
        System.out.println("[Transparent Crypto - " + role + "] X25519 shared secret calculated locally: "
                + sharedSecret);
        System.out.println("[Transparent Crypto - " + role + "] SHA-256 derived AES key: "
                + derivedKey);
    }

    private static String encode(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }

    private static String now() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
    }
}
