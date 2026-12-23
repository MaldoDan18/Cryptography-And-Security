import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.SwingUtilities;

public class ChatNode {
    private final Socket socket;
    private final String role;
    private final CountDownLatch shutdownLatch = new CountDownLatch(1);
    private final AtomicBoolean closing = new AtomicBoolean(false);
    private BufferedReader in;
    private PrintWriter out;
    private volatile boolean cryptoEnabled = false;
    private volatile boolean noSecretEnabled = false;
    private volatile Thread songThread;
    private volatile ChatWindow window;
    private SecretKeySpec aesKey;
    private String localPublicKey;
    private String peerPublicKey;

    public ChatNode(Socket socket, String role) {
        this.socket = socket;
        this.role = role;
    }

    public void run() {
        try {
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

            SwingUtilities.invokeAndWait(() -> {
                window = new ChatWindow(this, role);
                window.setVisible(true);
            });
            window.updateConnectionStatus("Connected as " + role + " - establishing secure session...");

            establishSharedKey();
            window.updateConnectionStatus("Secure connection established - " + role);

            Thread receiver = new Thread(this::receiveLoop, "receiver");
            receiver.setDaemon(true);
            receiver.start();

            shutdownLatch.await();
        } catch (Exception e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log("Error in " + role + ": " + cause);
        } finally {
            stopSong();
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            ChatWindow currentWindow = window;
            if (currentWindow != null) {
                currentWindow.disposeWindow();
            }
            shutdownLatch.countDown();
        }
    }

    private void establishSharedKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("X25519");
        KeyPair localPair = generator.generateKeyPair();
        localPublicKey = encode(localPair.getPublic().getEncoded());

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
        byte[] secret = agreement.generateSecret();

        byte[] derived = MessageDigest.getInstance("SHA-256").digest(secret);
        aesKey = new SecretKeySpec(derived, "AES");

        log("[Crypto] X25519 key agreement completed.");
        if (noSecretEnabled) {
            printCryptoDetails();
        }
    }

    synchronized void setCryptoEnabled(boolean enabled, boolean notifyPeer) {
        cryptoEnabled = enabled;
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.updateEncryptionState(enabled);
        }
        log("[System] Encryption " + (enabled ? "enabled" : "disabled")
                + (notifyPeer ? "; notifying the other endpoint." : "; synchronized with the peer."));
        if (enabled && noSecretEnabled) {
            printCryptoDetails();
        }
        if (notifyPeer) {
            out.println("SYS:CRYPTO:" + (enabled ? "ON" : "OFF"));
        }
    }

    synchronized void toggleNoSecret() {
        noSecretEnabled = !noSecretEnabled;
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.updateNoSecretState(noSecretEnabled);
        }
        log("[System] Transparent crypto view " + (noSecretEnabled ? "enabled" : "disabled") + ".");
        if (noSecretEnabled) {
            printCryptoDetails();
        }
    }

    synchronized void sendMessage(String plaintext) {
        if (plaintext.isEmpty() || closing.get()) {
            return;
        }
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
                String encryptedText = encode(packet);
                out.println("E:" + encryptedText);
                appendChatMessage(plaintext, true, false);
                appendEncryptedNotification(encryptedText, true);
            } else {
                String wireMessage = requiresPlaintextEscape(plaintext)
                        ? "P:" + encode(plaintext.getBytes(StandardCharsets.UTF_8))
                        : plaintext;
                out.println(wireMessage);
                appendChatMessage(plaintext, true, false);
            }
        } catch (Exception e) {
            log("[Error] Message could not be sent: " + e.getMessage());
        }
    }

    private void receiveLoop() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.equals("SYS:EXIT")) {
                    log("[System] The other endpoint closed the connection.");
                    closeConnection(false);
                    break;
                }
                if (line.equals("SYS:CRYPTO:ON")) {
                    setCryptoEnabled(true, false);
                    continue;
                }
                if (line.equals("SYS:CRYPTO:OFF")) {
                    setCryptoEnabled(false, false);
                    continue;
                }
                if (line.startsWith("E:")) {
                    try {
                        String encryptedText = line.substring(2);
                        byte[] packet = Base64.getDecoder().decode(encryptedText);
                        appendEncryptedNotification(encryptedText, false);
                        if (packet.length < 13) {
                            throw new IllegalArgumentException("Encrypted packet is too short.");
                        }
                        byte[] nonce = new byte[12];
                        byte[] ciphertext = new byte[packet.length - 12];
                        System.arraycopy(packet, 0, nonce, 0, 12);
                        System.arraycopy(packet, 12, ciphertext, 0, ciphertext.length);
                        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                        cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(128, nonce));
                        String plaintext = new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
                        appendDecryptedMessage(plaintext);
                    } catch (Exception ex) {
                        log("[Error] Message authentication/decryption failed.");
                    }
                } else if (line.startsWith("P:")) {
                    try {
                        String plaintext = new String(Base64.getDecoder().decode(line.substring(2)),
                                StandardCharsets.UTF_8);
                        appendChatMessage(plaintext, false, false);
                    } catch (IllegalArgumentException ex) {
                        log("[Error] Invalid escaped plaintext message received.");
                    }
                } else {
                    appendChatMessage(line, false, false);
                }
            }
        } catch (IOException e) {
            if (!socket.isClosed()) {
                log("[Error] Connection closed: " + e.getMessage());
            }
        } finally {
            closeConnection(false);
        }
    }

    void toggleSong() {
        if (isSongRunning()) {
            stopSong();
            return;
        }

        songThread = new Thread(() -> {
            try {
                for (String line : Cancion.LINES) {
                    if (Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    sendMessage(line);
                    Thread.sleep(1400);
                }
                log("[System] Song sending finished.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log("[System] Song sending interrupted.");
            } finally {
                updateSongState(false);
            }
        }, "song-sender");
        songThread.start();
        updateSongState(true);
        log("[System] Song sending started. Any key stops it.");
    }

    void stopSong() {
        Thread current = songThread;
        if (current != null && current.isAlive()) {
            current.interrupt();
        }
    }

    boolean isSongRunning() {
        Thread current = songThread;
        return current != null && current.isAlive();
    }

    void closeConnection(boolean notifyPeer) {
        if (!closing.compareAndSet(false, true)) {
            return;
        }
        stopSong();
        if (notifyPeer && out != null) {
            out.println("SYS:EXIT");
        }
        try {
            socket.close();
        } catch (IOException e) {
            log("[Error] Could not close the connection: " + e.getMessage());
        }
        shutdownLatch.countDown();
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.disposeWindow();
        }
    }

    private void updateSongState(boolean sending) {
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.updateSongState(sending);
        }
    }

    private void printCryptoDetails() {
        log("[Transparent Crypto - " + role + "] Local public key sent: " + localPublicKey);
        log("[Transparent Crypto - " + role + "] Peer public key received: " + peerPublicKey);
        log("[Transparent Crypto - " + role
                + "] Private key, shared secret, and derived AES key remain local and are not displayed.");
    }

    private void log(String message) {
        System.out.println(message);
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.appendMessage(message);
        }
    }

    private void appendChatMessage(String message, boolean outgoing, boolean encrypted) {
        String timestamp = now();
        System.out.println("[" + (outgoing ? "You" : peerName()) + " - " + timestamp + "] "
                + (encrypted ? "[Encrypted] " : "[Plaintext] ") + message);
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.appendChatMessage(message, outgoing, encrypted);
        }
    }

    private void appendEncryptedNotification(String message, boolean outgoing) {
        String timestamp = now();
        System.out.println("[" + (outgoing ? "You" : peerName()) + " - " + timestamp
                + "] [Encrypted] " + message);
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.appendEncryptedNotification(message, outgoing);
        }
    }

    private void appendDecryptedMessage(String message) {
        String timestamp = now();
        System.out.println("[" + peerName() + " - " + timestamp + "] [Decrypted] - " + message);
        ChatWindow currentWindow = window;
        if (currentWindow != null) {
            currentWindow.appendDecryptedMessage(message);
        }
    }

    private String peerName() {
        return "CLIENT".equals(role) ? "SERVER" : "CLIENT";
    }

    private static boolean requiresPlaintextEscape(String message) {
        return message.startsWith("E:") || message.startsWith("P:") || message.startsWith("SYS:");
    }

    private static String encode(byte[] value) {
        return Base64.getEncoder().encodeToString(value);
    }

    private static String now() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
    }
}
