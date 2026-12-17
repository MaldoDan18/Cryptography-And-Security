import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.Color;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

public final class ChatWindow extends JFrame {
    private final ChatNode chatNode;
    private final JPanel conversation = new JPanel();
    private final JScrollPane conversationScroll = new JScrollPane(conversation);
    private final JTextField messageInput = new JTextField();
    private final JButton encryptionButton = new JButton();
    private final JButton noSecretButton = new JButton();
    private final JButton songButton = new JButton("Send song");
    private final JLabel connectionStatus;
    private final KeyEventDispatcher songKeyGuard;
    private boolean encryptionEnabled;

    public ChatWindow(ChatNode chatNode, String role) {
        super("Secure Chat - " + role);
        this.chatNode = chatNode;
        this.songKeyGuard = event -> {
            if (event.getID() == KeyEvent.KEY_PRESSED && this.chatNode.isSongRunning()) {
                this.chatNode.stopSong();
                return true;
            }
            return false;
        };
        this.connectionStatus = new JLabel("Connected as " + role);

        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        int gap = 12;
        int windowWidth = Math.min(850, Math.max(620, (screenSize.width - gap * 3) / 2));
        int windowHeight = Math.min(520, screenSize.height - gap * 2);
        setMinimumSize(new Dimension(Math.min(620, windowWidth), 420));
        setSize(windowWidth, windowHeight);
        setLocationByPlatform(false);
        int x = "SERVER".equals(role) ? screenSize.width - windowWidth - gap : gap;
        int y = Math.max(gap, (screenSize.height - windowHeight) / 2);
        setLocation(x, y);

        conversation.setLayout(new BoxLayout(conversation, BoxLayout.Y_AXIS));
        conversation.setBackground(new Color(242, 239, 232));
        conversation.setBorder(BorderFactory.createEmptyBorder(10, 8, 10, 8));
        conversationScroll.setBorder(BorderFactory.createEmptyBorder());
        conversationScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
        conversationScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        conversationScroll.getViewport().setBackground(conversation.getBackground());

        JPanel chatPanel = new JPanel(new BorderLayout(8, 8));
        chatPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 6));
        chatPanel.add(conversationScroll, BorderLayout.CENTER);

        JButton sendButton = new JButton("Send");
        sendButton.addActionListener(event -> sendCurrentMessage());
        messageInput.addActionListener(event -> sendCurrentMessage());

        JPanel composePanel = new JPanel(new BorderLayout(8, 0));
        composePanel.add(messageInput, BorderLayout.CENTER);
        composePanel.add(sendButton, BorderLayout.EAST);
        chatPanel.add(composePanel, BorderLayout.SOUTH);

        JPanel optionsPanel = new JPanel();
        optionsPanel.setLayout(new javax.swing.BoxLayout(optionsPanel, javax.swing.BoxLayout.Y_AXIS));
        optionsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, getForeground()),
                BorderFactory.createEmptyBorder(12, 10, 12, 10)));
        optionsPanel.setPreferredSize(new Dimension(180, 0));
        optionsPanel.add(new JLabel("Options"));
        optionsPanel.add(Box.createVerticalStrut(12));

        encryptionButton.addActionListener(event ->
                chatNode.setCryptoEnabled(!encryptionEnabled, true));
        noSecretButton.addActionListener(event -> chatNode.toggleNoSecret());
        songButton.addActionListener(event -> chatNode.toggleSong());
        JButton exitButton = new JButton("Exit");
        exitButton.addActionListener(event -> chatNode.closeConnection(true));

        for (JButton button : new JButton[]{encryptionButton, noSecretButton, songButton, exitButton}) {
            button.setAlignmentX(LEFT_ALIGNMENT);
            button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            optionsPanel.add(button);
            optionsPanel.add(Box.createVerticalStrut(8));
        }

        JPanel mainPanel = new JPanel(new BorderLayout());
        mainPanel.add(chatPanel, BorderLayout.CENTER);
        mainPanel.add(optionsPanel, BorderLayout.EAST);
        add(connectionStatus, BorderLayout.NORTH);
        add(mainPanel, BorderLayout.CENTER);
        connectionStatus.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        updateEncryptionState(false);
        updateNoSecretState(false);
        updateSongState(false);

        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .addKeyEventDispatcher(songKeyGuard);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                chatNode.closeConnection(true);
            }

            @Override
            public void windowClosed(WindowEvent event) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager()
                        .removeKeyEventDispatcher(songKeyGuard);
            }
        });
    }

    private void sendCurrentMessage() {
        String message = messageInput.getText();
        messageInput.setText("");
        chatNode.sendMessage(message);
        messageInput.requestFocusInWindow();
    }

    void appendMessage(String message) {
        addBubble("System", message, false, true);
    }

    void appendChatMessage(String sender, String message, boolean outgoing, boolean encrypted,
            String timestamp) {
        addBubble(sender, (encrypted ? "Encrypted" : "Plaintext") + " - " + message
                + "  (" + timestamp + ")", outgoing, false);
    }

    private void addBubble(String sender, String message, boolean outgoing, boolean system) {
        onEventThread(() -> {
            JPanel row = new JPanel(new FlowLayout(
                    system ? FlowLayout.CENTER : outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 8, 4));
            row.setOpaque(false);
            row.setAlignmentX(LEFT_ALIGNMENT);

            JPanel bubble = new JPanel();
            bubble.setLayout(new BoxLayout(bubble, BoxLayout.Y_AXIS));
            bubble.setBorder(BorderFactory.createEmptyBorder(7, 10, 7, 10));
            bubble.setBackground(system
                    ? new Color(218, 218, 218)
                    : outgoing ? new Color(212, 239, 203) : Color.WHITE);

            if (!system && !outgoing) {
                JLabel senderLabel = new JLabel(sender);
                senderLabel.setFont(senderLabel.getFont().deriveFont(Font.BOLD, 11f));
                senderLabel.setAlignmentX(LEFT_ALIGNMENT);
                bubble.add(senderLabel);
            }

            JTextArea body = new JTextArea(message);
            body.setEditable(false);
            body.setFocusable(false);
            body.setLineWrap(true);
            body.setWrapStyleWord(true);
            body.setOpaque(false);
            body.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, system ? 12 : 14));
            body.setColumns(system ? 58 : 38);
            body.setAlignmentX(LEFT_ALIGNMENT);
            bubble.add(body);

            row.add(bubble);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
            conversation.add(row);
            conversation.revalidate();
            conversation.repaint();
            conversationScroll.getVerticalScrollBar()
                    .setValue(conversationScroll.getVerticalScrollBar().getMaximum());
        });
    }

    void updateConnectionStatus(String status) {
        onEventThread(() -> connectionStatus.setText(status));
    }

    void updateEncryptionState(boolean enabled) {
        onEventThread(() -> {
            encryptionEnabled = enabled;
            encryptionButton.setText(enabled ? "Encryption: ON" : "Encryption: OFF");
        });
    }

    void updateNoSecretState(boolean enabled) {
        onEventThread(() -> {
            noSecretButton.setText(enabled ? "NoSecret: ON" : "NoSecret: OFF");
        });
    }

    void updateSongState(boolean sending) {
        onEventThread(() -> songButton.setText(sending ? "Stop song" : "Send song"));
    }

    void disposeWindow() {
        onEventThread(this::dispose);
    }

    private static void onEventThread(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }
}
