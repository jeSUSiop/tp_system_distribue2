package org.example;

import org.example.AuthService;
import org.example.RmiAuthClient;

import java.io.*;
import java.net.*;
import java.rmi.RemoteException;
import java.text.SimpleDateFormat;
import java.util.*;

public class SmtpServer extends Thread {
    private int port;
    private ServerMonitor monitor;
    private ServerSocket serverSocket;
    private volatile boolean isRunning = false;
    private int clientCounter = 0;

    public SmtpServer(int port, ServerMonitor monitor) {
        this.port    = port;
        this.monitor = monitor;
    }

    public void stopServer() {
        isRunning = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException e) {
            monitor.log("Erreur lors de l'arrêt: " + e.getMessage());
        }
    }

    @Override
    public void run() {
        isRunning = true;
        try {
            serverSocket = new ServerSocket(port);
            monitor.log("Système : Serveur SMTP démarré sur le port " + port);
            while (isRunning) {
                Socket clientSocket = serverSocket.accept();
                clientCounter++;
                String clientId = "Client" + clientCounter;
                monitor.log("Événement : Nouvelle connexion - " + clientId
                        + " (" + clientSocket.getInetAddress() + ")");
                monitor.clientConnected();
                new SmtpSession(clientSocket, monitor, clientId).start();
            }
        } catch (IOException e) {
            if (isRunning) {
                monitor.log("Erreur Serveur: " + e.getMessage());
            }
        }
    }
}

class SmtpSession extends Thread {

    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private ServerMonitor monitor;
    private String clientId;

    // automate original — inchangé
    private enum SmtpState {
        CONNECTED, HELO_RECEIVED, MAIL_FROM_SET, RCPT_TO_SET, DATA_RECEIVING
    }

    private SmtpState state;
    private String sender;
    private List<String> recipients;
    private StringBuilder dataBuffer;

    public SmtpSession(Socket socket, ServerMonitor monitor, String clientId) {
        this.socket     = socket;
        this.monitor    = monitor;
        this.clientId   = clientId;
        this.state      = SmtpState.CONNECTED;
        this.recipients = new ArrayList<>();
        this.dataBuffer = new StringBuilder();
    }

    private void sendResponse(String response) {
        out.println(response);
        monitor.log("Serveur -> " + response);
    }

    @Override
    public void run() {
        try {
            in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);

            sendResponse("220 smtp.example.com Service Ready");

            String line;
            while ((line = in.readLine()) != null) {
                monitor.log(clientId + " -> " + line);

                if (state == SmtpState.DATA_RECEIVING) {
                    if (line.equals(".")) {
                        storeEmail(dataBuffer.toString());
                        dataBuffer.setLength(0);
                        state = SmtpState.HELO_RECEIVED;
                        sendResponse("250 OK: Message accepted for delivery");
                    } else {
                        dataBuffer.append(line).append("\r\n");
                    }
                    continue;
                }

                String command  = extractToken(line).toUpperCase();
                String argument = extractArgument(line);

                switch (command) {
                    case "HELO":
                    case "EHLO": handleHelo(argument);     break;
                    case "MAIL": handleMailFrom(argument); break;
                    case "RCPT": handleRcptTo(argument);   break;
                    case "DATA": handleData();             break;
                    case "QUIT": handleQuit(); return;
                    default: sendResponse("500 Command unrecognized"); break;
                }
            }
        } catch (IOException e) {
            monitor.log("Événement : Erreur de connexion avec "
                    + clientId + " - " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException e) { /* ignore */ }
            monitor.clientDisconnected();
            monitor.log("Événement : Déconnexion de " + clientId);
        }
    }

    // ============================================================
    //  HELO / EHLO — inchangé
    // ============================================================

    private void handleHelo(String arg) {
        state = SmtpState.HELO_RECEIVED;
        sender = "";
        recipients.clear();
        sendResponse("250 Hello " + arg);
    }

    // ============================================================
    //  MAIL FROM — ajout vérification RMI expéditeur (section 4.2)
    //  "Avant l'envoi d'un email, le serveur SMTP vérifie que
    //   l'expéditeur est un utilisateur valide"
    // ============================================================

    private void handleMailFrom(String arg) {
        if (!arg.toUpperCase().matches("^FROM:\\s*<[^>]+>$")) {
            sendResponse("501 Syntax error in parameters or arguments");
            return;
        }
        String potentialEmail = arg.substring(5).trim();
        potentialEmail = potentialEmail.substring(1, potentialEmail.length() - 1).trim();

        String email = extractEmail(potentialEmail);
        if (email == null) {
            sendResponse("501 Syntax error in parameters or arguments");
            return;
        }

        // Vérification RMI : l'expéditeur doit être un utilisateur valide
        String username = email.split("@")[0];
        try {
            AuthService auth = RmiAuthClient.getService();
            if (auth == null || !auth.userExists(username)) {
                sendResponse("550 Sender not found: " + email);
                return;
            }
        } catch (RemoteException e) {
            monitor.log("Erreur RMI userExists: " + e.getMessage());
            sendResponse("451 Service temporarily unavailable");
            return;
        }

        sender = email;
        state  = SmtpState.MAIL_FROM_SET;
        sendResponse("250 OK");
    }

    // ============================================================
    //  RCPT TO — vérification RMI destinataire — inchangé
    // ============================================================

    private void handleRcptTo(String arg) {
        if (state != SmtpState.MAIL_FROM_SET && state != SmtpState.RCPT_TO_SET) {
            sendResponse("503 Bad sequence of commands");
            return;
        }
        if (!arg.toUpperCase().startsWith("TO:")) {
            sendResponse("501 Syntax error in parameters or arguments");
            return;
        }
        String potentialEmail = arg.substring(3).trim();
        String email          = extractEmail(potentialEmail);
        if (email == null) {
            sendResponse("501 Syntax error in parameters or arguments");
            return;
        }

        // Vérification RMI que le destinataire existe
        String username = email.split("@")[0];
        try {
            AuthService auth = RmiAuthClient.getService();
            if (auth == null || !auth.userExists(username)) {
                sendResponse("550 User does not exist: " + email);
                return;
            }
        } catch (RemoteException e) {
            monitor.log("Erreur RMI userExists: " + e.getMessage());
            sendResponse("451 Service temporarily unavailable");
            return;
        }

        File userDir = new File("mailserver/" + username);
        userDir.mkdirs();

        recipients.add(email);
        state = SmtpState.RCPT_TO_SET;
        sendResponse("250 OK");
    }

    // ============================================================
    //  DATA — inchangé
    // ============================================================

    private void handleData() {
        if (state != SmtpState.RCPT_TO_SET || recipients.isEmpty()) {
            sendResponse("503 Bad sequence of commands");
            return;
        }
        state = SmtpState.DATA_RECEIVING;
        sendResponse("354 Start mail input; end with <CRLF>.<CRLF>");
    }

    // ============================================================
    //  QUIT — inchangé
    // ============================================================

    private void handleQuit() {
        sendResponse("221 smtp.example.com Service closing transmission channel");
    }

    // ============================================================
    //  Stockage email — inchangé
    // ============================================================

    private void storeEmail(String data) {
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());

        for (String recipient : recipients) {
            String username = recipient.split("@")[0];
            File   userDir  = new File("mailserver/" + username);
            if (!userDir.exists()) userDir.mkdirs();
            File emailFile = new File(userDir, timestamp + ".txt");

            try (PrintWriter writer = new PrintWriter(new FileWriter(emailFile))) {
                writer.println("From: " + sender);
                writer.println("To: " + String.join(", ", recipients));
                writer.println("Date: " + new SimpleDateFormat(
                        "EEE, dd MMM yyyy HH:mm:ss Z").format(new Date()));
                writer.println("Subject: Test Email");
                writer.println();
                writer.print(data);
                monitor.log("Système : Email stocké pour "
                        + recipient + " dans " + emailFile.getName());
            } catch (IOException e) {
                monitor.log("Erreur système : Impossible d'enregistrer l'email ("
                        + e.getMessage() + ")");
            }
        }
    }

    // ============================================================
    //  Utilitaires — inchangés
    // ============================================================

    private String extractToken(String line) {
        String[] parts = line.split(" ");
        return parts.length > 0 ? parts[0] : "";
    }

    private String extractArgument(String line) {
        int index = line.indexOf(' ');
        return index > 0 ? line.substring(index).trim() : "";
    }

    private String extractEmail(String input) {
        input = input.replaceAll("[<>]", "");
        if (input.contains("@")
                && input.indexOf("@") > 0
                && input.indexOf("@") < input.length() - 1) {
            return input;
        }
        return null;
    }
}

