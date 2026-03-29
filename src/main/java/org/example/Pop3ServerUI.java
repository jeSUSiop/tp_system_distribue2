package org.example;

import javax.swing.*;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;

public class Pop3ServerUI extends JFrame implements ServerMonitor {
    private JTextArea logArea;
    private JButton startButton;
    private JButton stopButton;
    private JLabel clientCountLabel;
    private JLabel statusLabel;

    private int activeClients = 0;
    private Pop3Server pop3Server;
    private static final int PORT = 110; //

    public Pop3ServerUI() {
        setTitle("Supervision - Serveur POP3 (Port " + PORT + ")");
        setSize(700, 500);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout());

        // Panneau supérieur
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        startButton = new JButton("Démarrer");
        stopButton = new JButton("Arrêter");
        stopButton.setEnabled(false);

        statusLabel = new JLabel("Statut: ARRÊTÉ  |");
        statusLabel.setForeground(Color.RED);
        clientCountLabel = new JLabel("Clients connectés: 0");

        controlPanel.add(startButton);
        controlPanel.add(stopButton);
        controlPanel.add(new JLabel("  ")); // Espace
        controlPanel.add(statusLabel);
        controlPanel.add(clientCountLabel);

        add(controlPanel, BorderLayout.NORTH);

        // Zone d'historique
        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane scrollPane = new JScrollPane(logArea);
        add(scrollPane, BorderLayout.CENTER);

        // Actions
        startButton.addActionListener(e -> startServer());
        stopButton.addActionListener(e -> stopServer());
    }

    private void startServer() {
        pop3Server = new Pop3Server(PORT, this);
        pop3Server.start();

        startButton.setEnabled(false);
        stopButton.setEnabled(true);
        statusLabel.setText("Statut: EN LIGNE  |");
        statusLabel.setForeground(new Color(0, 153, 0));
        log("=== DÉMARRAGE DU SERVEUR POP3 SUR LE PORT " + PORT + " ===");
    }

    private void stopServer() {
        if (pop3Server != null) {
            pop3Server.stopServer();
        }
        startButton.setEnabled(true);
        stopButton.setEnabled(false);
        statusLabel.setText("Statut: ARRÊTÉ  |");
        statusLabel.setForeground(Color.RED);
        log("=== ARRÊT DU SERVEUR POP3 ===");

        activeClients = 0;
        updateClientLabel();
    }

    @Override
    public void log(String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
        SwingUtilities.invokeLater(() -> {
            logArea.append("[" + timestamp + "] " + message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    @Override
    public synchronized void clientConnected() {
        activeClients++;
        updateClientLabel();
    }

    @Override
    public synchronized void clientDisconnected() {
        activeClients--;
        if (activeClients < 0) activeClients = 0;
        updateClientLabel();
    }

    private void updateClientLabel() {
        SwingUtilities.invokeLater(() -> clientCountLabel.setText("Clients connectés: " + activeClients));
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            new Pop3ServerUI().setVisible(true);
        });
    }
}