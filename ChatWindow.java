import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.KeyEventDispatcher;
import java.awt.Color;
import java.awt.Toolkit;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JScrollBar;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicScrollBarUI;

public final class ChatWindow extends JFrame {
    private static final String UI_FONT = findUiFont();
    private static final Color WINDOW_BACKGROUND = new Color(232, 231, 227);
    private static final Color CHAT_BACKGROUND = new Color(246, 243, 236);
    private static final Color OPTIONS_BACKGROUND = new Color(224, 226, 228);
    private final ChatNode chatNode;
    private final JPanel conversation = new ScrollablePanel();
    private final JScrollPane conversationScroll = new JScrollPane(conversation);
    private final List<MessageEntry> messageHistory = new ArrayList<>();
    private final JTextField messageInput = new RoundedTextField();
    private final JButton encryptionButton = new JButton();
    private final JButton noSecretButton = new JButton();
    private final JButton songButton = new JButton("Send song");
    private final JLabel connectionStatus;
    private final KeyEventDispatcher songKeyGuard;
    private boolean encryptionEnabled;
    private int lastBubbleWidth;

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
        connectionStatus.setHorizontalAlignment(JLabel.CENTER);
        connectionStatus.setFont(new Font(UI_FONT, Font.BOLD, 13));

        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        getContentPane().setBackground(WINDOW_BACKGROUND);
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
        conversation.setBackground(CHAT_BACKGROUND);
        conversation.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        conversationScroll.setBorder(BorderFactory.createEmptyBorder());
        conversationScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        conversationScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        conversationScroll.getVerticalScrollBar().setUI(new SlimScrollBarUI());
        conversationScroll.getVerticalScrollBar().setPreferredSize(new Dimension(12, 0));
        conversationScroll.getVerticalScrollBar().setUnitIncrement(24);
        conversationScroll.getViewport().setBackground(conversation.getBackground());
        conversationScroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                int width = conversationScroll.getViewport().getWidth();
                if (width > 0 && width != lastBubbleWidth) {
                    lastBubbleWidth = width;
                    rebuildConversation(false, conversationScroll.getVerticalScrollBar().getValue());
                }
            }
        });

        JPanel chatPanel = new JPanel(new BorderLayout(8, 8));
        chatPanel.setBackground(CHAT_BACKGROUND);
        chatPanel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 8));
        chatPanel.add(conversationScroll, BorderLayout.CENTER);

        JButton sendButton = new RoundedButton("Send");
        styleSendButton(sendButton);
        sendButton.addActionListener(event -> sendCurrentMessage());
        messageInput.addActionListener(event -> sendCurrentMessage());
        messageInput.setFont(new Font(UI_FONT, Font.PLAIN, 13));
        messageInput.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
        messageInput.setOpaque(false);
        messageInput.setBackground(Color.WHITE);

        JPanel composePanel = new JPanel(new BorderLayout(8, 0));
        composePanel.setBackground(CHAT_BACKGROUND);
        composePanel.add(messageInput, BorderLayout.CENTER);
        composePanel.add(sendButton, BorderLayout.EAST);
        chatPanel.add(composePanel, BorderLayout.SOUTH);

        JPanel optionsPanel = new JPanel();
        optionsPanel.setLayout(new javax.swing.BoxLayout(optionsPanel, javax.swing.BoxLayout.Y_AXIS));
        optionsPanel.setBackground(OPTIONS_BACKGROUND);
        optionsPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, new Color(211, 213, 214)),
                BorderFactory.createEmptyBorder(14, 12, 12, 12)));
        optionsPanel.setPreferredSize(new Dimension(180, 0));
        JLabel optionsTitle = new JLabel("Options", JLabel.CENTER);
        optionsTitle.setFont(new Font(UI_FONT, Font.BOLD, 13));
        optionsTitle.setAlignmentX(CENTER_ALIGNMENT);
        optionsPanel.add(optionsTitle);
        optionsPanel.add(Box.createVerticalStrut(12));

        encryptionButton.addActionListener(event ->
                chatNode.setCryptoEnabled(!encryptionEnabled, true));
        noSecretButton.addActionListener(event -> chatNode.toggleNoSecret());
        songButton.addActionListener(event -> chatNode.toggleSong());
        JButton exitButton = new JButton("Exit");
        exitButton.addActionListener(event -> chatNode.closeConnection(true));

        for (JButton button : new JButton[]{encryptionButton, noSecretButton, songButton, exitButton}) {
            styleButton(button);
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
        mainPanel.setBackground(WINDOW_BACKGROUND);
        connectionStatus.setOpaque(true);
        connectionStatus.setBackground(WINDOW_BACKGROUND);
        connectionStatus.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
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
        addBubble(oneLine(message), false, true, false);
    }

    void appendChatMessage(String message, boolean outgoing, boolean encrypted) {
        addBubble((encrypted ? "[Encrypted] - " : "[Plaintext] - ") + oneLine(message),
                outgoing, false, false);
    }

    void appendEncryptedNotification(String message, boolean outgoing) {
        addBubble("[Encrypted] - " + oneLine(message), outgoing, false, true);
    }

    void appendDecryptedMessage(String message) {
        addBubble("[Decrypted] - " + oneLine(message), false, false, false);
    }

    private void addBubble(String message, boolean outgoing, boolean system, boolean encryptedNotice) {
        onEventThread(() -> {
            JScrollBar scrollBar = conversationScroll.getVerticalScrollBar();
            boolean followLatest = scrollBar.getValue() + scrollBar.getVisibleAmount()
                    >= scrollBar.getMaximum() - 4;
            MessageEntry entry = new MessageEntry(message, outgoing, system, encryptedNotice);
            messageHistory.add(entry);
            int availableWidth = availableChatWidth();
            conversation.add(createMessageRow(entry, availableWidth));
            conversation.revalidate();
            conversation.repaint();
            if (followLatest) {
                SwingUtilities.invokeLater(() ->
                        scrollBar.setValue(scrollBar.getMaximum()));
            }
        });
    }

    private void rebuildConversation(boolean followLatest, int previousScrollValue) {
        int availableWidth = availableChatWidth();
        conversation.removeAll();
        for (MessageEntry entry : messageHistory) {
            conversation.add(createMessageRow(entry, availableWidth));
        }
        conversation.revalidate();
        conversation.repaint();

        SwingUtilities.invokeLater(() -> {
            JScrollBar scrollBar = conversationScroll.getVerticalScrollBar();
            scrollBar.setValue(followLatest
                    ? scrollBar.getMaximum()
                    : Math.min(previousScrollValue, scrollBar.getMaximum()));
        });
    }

    private JPanel createMessageRow(MessageEntry entry, int availableWidth) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));

        double widthRatio = entry.system ? 0.78 : 0.68;
        int bubbleWidth = Math.max(1, (int) (availableWidth * widthRatio));
        int textWidth = Math.max(1, bubbleWidth - 24);
        Font textFont = new Font(UI_FONT, Font.PLAIN, entry.encryptedNotice ? 11 : 13);
        JTextArea body = new JTextArea(entry.message);
        body.setEditable(false);
        body.setFocusable(false);
        body.setLineWrap(true);
        body.setWrapStyleWord(false);
        body.setOpaque(false);
        body.setFont(textFont);
        body.setColumns(1);
        body.setRows(1);
        body.setBorder(BorderFactory.createEmptyBorder());

        FontMetrics metrics = body.getFontMetrics(textFont);
        int lineCount = wrappedLineCount(entry.message, metrics, textWidth);
        int bodyHeight = Math.max(metrics.getHeight(), lineCount * metrics.getHeight());
        body.setPreferredSize(new Dimension(textWidth, bodyHeight));
        body.setMinimumSize(new Dimension(textWidth, bodyHeight));
        body.setMaximumSize(new Dimension(textWidth, bodyHeight));

        Color bubbleColor = entry.encryptedNotice
                ? new Color(207, 220, 228)
                : entry.system ? new Color(218, 218, 218)
                : entry.outgoing ? new Color(212, 239, 203) : Color.WHITE;
        JPanel bubble = new RoundedPanel(bubbleColor);
        bubble.setLayout(new BorderLayout());
        bubble.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        bubble.add(body, BorderLayout.CENTER);
        bubble.setPreferredSize(new Dimension(bubbleWidth, bodyHeight + 16));
        bubble.setMinimumSize(new Dimension(bubbleWidth, bodyHeight + 16));
        bubble.setMaximumSize(new Dimension(bubbleWidth, bodyHeight + 16));

        if (entry.system) {
            row.add(bubble, BorderLayout.CENTER);
        } else {
            row.add(bubble, entry.outgoing ? BorderLayout.EAST : BorderLayout.WEST);
        }
        int rowHeight = bodyHeight + 28;
        row.setPreferredSize(new Dimension(availableWidth, rowHeight));
        row.setMinimumSize(new Dimension(availableWidth, rowHeight));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, rowHeight));
        return row;
    }

    private static final class RoundedPanel extends JPanel {
        private final Color fillColor;

        private RoundedPanel(Color fillColor) {
            this.fillColor = fillColor;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D graphics2D = (Graphics2D) graphics.create();
            graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            graphics2D.setColor(fillColor);
            graphics2D.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 16, 16);
            graphics2D.dispose();
        }
    }

    private static String findUiFont() {
        for (String family : GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames()) {
            if ("Poppins".equalsIgnoreCase(family)) {
                return family;
            }
        }
        return Font.SANS_SERIF;
    }

    private static void styleButton(JButton button) {
        button.setFont(new Font(UI_FONT, Font.BOLD, 12));
        button.setFocusPainted(false);
        button.setBackground(new Color(239, 241, 242));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(202, 205, 207)),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
    }

    private static void styleSendButton(JButton button) {
        button.setFont(new Font(UI_FONT, Font.BOLD, 12));
        button.setForeground(new Color(42, 48, 52));
        button.setBackground(new Color(224, 229, 231));
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setBorder(BorderFactory.createEmptyBorder(7, 17, 7, 17));
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
    }

    private static final class RoundedButton extends JButton {
        private RoundedButton(String label) {
            super(label);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D graphics2D = (Graphics2D) graphics.create();
            graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            Color fill = getModel().isPressed()
                    ? getBackground().darker()
                    : getBackground();
            graphics2D.setColor(fill);
            graphics2D.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 20, 20);
            graphics2D.dispose();
            super.paintComponent(graphics);
        }
    }

    private static final class RoundedTextField extends JTextField {
        private RoundedTextField() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D graphics2D = (Graphics2D) graphics.create();
            graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            graphics2D.setColor(getBackground());
            graphics2D.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            graphics2D.setColor(new Color(205, 207, 207));
            graphics2D.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
            graphics2D.dispose();
            super.paintComponent(graphics);
        }
    }

    private static final class SlimScrollBarUI extends BasicScrollBarUI {
        private static final Color TRACK_COLOR = new Color(246, 243, 236);
        private static final Color THUMB_COLOR = new Color(190, 194, 194);

        @Override
        protected void configureScrollBarColors() {
            trackColor = TRACK_COLOR;
            thumbColor = THUMB_COLOR;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return zeroSizeButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return zeroSizeButton();
        }

        @Override
        protected void paintTrack(Graphics graphics, javax.swing.JComponent component,
                java.awt.Rectangle bounds) {
            graphics.setColor(TRACK_COLOR);
            graphics.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
        }

        @Override
        protected void paintThumb(Graphics graphics, javax.swing.JComponent component,
                java.awt.Rectangle bounds) {
            if (bounds.isEmpty() || !scrollbar.isEnabled()) {
                return;
            }
            Graphics2D graphics2D = (Graphics2D) graphics.create();
            graphics2D.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            graphics2D.setColor(THUMB_COLOR);
            int thumbWidth = Math.max(6, bounds.width - 6);
            int x = bounds.x + (bounds.width - thumbWidth) / 2;
            graphics2D.fillRoundRect(x, bounds.y + 2, thumbWidth,
                    Math.max(10, bounds.height - 4), thumbWidth, thumbWidth);
            graphics2D.dispose();
        }

        @Override
        protected Dimension getMinimumThumbSize() {
            return new Dimension(8, 30);
        }

        private JButton zeroSizeButton() {
            JButton button = new JButton();
            button.setPreferredSize(new Dimension(0, 0));
            button.setMinimumSize(new Dimension(0, 0));
            button.setMaximumSize(new Dimension(0, 0));
            return button;
        }
    }

    private int availableChatWidth() {
        int viewportWidth = conversationScroll.getViewport().getWidth();
        return viewportWidth > 0 ? Math.max(1, viewportWidth - 20) : 220;
    }

    private static int wrappedLineCount(String text, FontMetrics metrics, int width) {
        int lines = 1;
        int currentWidth = 0;
        String[] words = text.split(" ", -1);
        for (String word : words) {
            int wordWidth = metrics.stringWidth(word);
            if (wordWidth > width) {
                if (currentWidth > 0) {
                    lines++;
                    currentWidth = 0;
                }
                for (int i = 0; i < word.length(); i++) {
                    int charWidth = metrics.charWidth(word.charAt(i));
                    if (currentWidth + charWidth > width && currentWidth > 0) {
                        lines++;
                        currentWidth = 0;
                    }
                    currentWidth += charWidth;
                }
            } else if (currentWidth == 0) {
                currentWidth = wordWidth;
            } else if (currentWidth + metrics.charWidth(' ') + wordWidth <= width) {
                currentWidth += metrics.charWidth(' ') + wordWidth;
            } else {
                lines++;
                currentWidth = wordWidth;
            }
        }
        return lines;
    }

    private static final class MessageEntry {
        private final String message;
        private final boolean outgoing;
        private final boolean system;
        private final boolean encryptedNotice;

        private MessageEntry(String message, boolean outgoing, boolean system, boolean encryptedNotice) {
            this.message = oneLine(message);
            this.outgoing = outgoing;
            this.system = system;
            this.encryptedNotice = encryptedNotice;
        }
    }

    private static final class ScrollablePanel extends JPanel implements javax.swing.Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return Math.max(24, visibleRect.height - 24);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static String oneLine(String message) {
        return message.replaceAll("\\R+", " ").trim();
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
