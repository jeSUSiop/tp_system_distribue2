package org.example;

import java.io.*;
import java.net.*;
import java.rmi.RemoteException;
import java.sql.*;
import java.util.*;

public class ImapServer extends Thread {
    private int port;
    private ServerMonitor monitor;
    private ServerSocket serverSocket;
    private volatile boolean isRunning = false;
    private int clientCounter = 0;

    public ImapServer(int port, ServerMonitor monitor) {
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
            while (isRunning) {
                Socket clientSocket = serverSocket.accept();
                clientCounter++;
                String clientId = "Client" + clientCounter;
                monitor.log("Événement : Nouvelle connexion - " + clientId + " (" + clientSocket.getInetAddress() + ")");
                monitor.clientConnected();
                new ImapSession(clientSocket, monitor, clientId).start();
            }
        } catch (IOException e) {
            if (isRunning) monitor.log("Erreur Serveur: " + e.getMessage());
        }
    }
}

class ImapSession extends Thread {
    enum State { NON_AUTHENTICATED, AUTHENTICATED, SELECTED, LOGOUT }

    private State state = State.NON_AUTHENTICATED;
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private ServerMonitor monitor;
    private String clientId;
    private String username;
    private List<ImapDbEmail> messages = new ArrayList<>();

    public ImapSession(Socket socket, ServerMonitor monitor, String clientId) {
        this.socket   = socket;
        this.monitor  = monitor;
        this.clientId = clientId;
    }

    @Override
    public void run() {
        try {
            in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);

            send("* OK IMAP4rev2 Service Ready");

            String line;
            while ((line = in.readLine()) != null) {
                monitor.log(clientId + " -> " + line);

                String[] parts   = line.split(" ", 3);
                String   tag     = parts[0];
                String   command = parts.length > 1 ? parts[1].toUpperCase() : "";
                String   args    = parts.length > 2 ? parts[2] : "";

                switch (command) {
                    case "LOGIN":  cmdLOGIN(tag, args);  break;
                    case "SELECT": cmdSELECT(tag, args); break;
                    case "FETCH":  cmdFETCH(tag, args);  break;
                    case "STORE":  cmdSTORE(tag, args);  break;
                    case "SEARCH": cmdSEARCH(tag, args); break;
                    case "LOGOUT": cmdLOGOUT(tag); return;
                    default: send(tag + " BAD Unknown command");
                }
            }
        } catch (Exception e) {
            monitor.log("Événement : Erreur de connexion avec " + clientId + " - " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException e) { /* Ignore */ }
            monitor.clientDisconnected();
            monitor.log("Événement : Déconnexion de " + clientId);
        }
    }

    private void cmdLOGIN(String tag, String args) {
        if (state != State.NON_AUTHENTICATED) {
            send(tag + " BAD Already authenticated");
            return;
        }
        String[] p = args.split(" ");
        if (p.length < 2) {
            send(tag + " BAD Invalid arguments");
            return;
        }

        String user  = p[0];
        String token = p[1]; // Dans l'architecture stricte, ceci doit être un Token !

        try {
            AuthService auth = RmiAuthClient.getService();
            if (auth == null) {
                send(tag + " NO Auth service unavailable");
                return;
            }

            // Vérification exclusive du Token via RMI
            String tokenUser = auth.checkToken(token);
            if (tokenUser != null && tokenUser.equals(user)) {
                username = user;
                monitor.log("Système : " + clientId + " authentifié via Token pour " + username);
            } else {
                send(tag + " NO Invalid token. Password login disabled.");
                return;
            }

        } catch (RemoteException e) {
            monitor.log("Erreur RMI: " + e.getMessage());
            send(tag + " NO Service temporarily unavailable");
            return;
        }

        state = State.AUTHENTICATED;
        send(tag + " OK LOGIN completed");
    }

    private void cmdSELECT(String tag, String mailbox) {
        if (state != State.AUTHENTICATED) { send(tag + " BAD Command not allowed now"); return; }
        if (!mailbox.equalsIgnoreCase("INBOX")) { send(tag + " NO Mailbox does not exist"); return; }

        messages.clear();
        String query = "{CALL fetchemails(?)}";
        try (Connection conn = DatabaseConfig.getConnection();
             CallableStatement stmt = conn.prepareCall(query)) {
            stmt.setString(1, username);
            ResultSet rs = stmt.executeQuery();
            int imapId = 1;
            while (rs.next()) {
                messages.add(new ImapDbEmail(rs.getInt("id"), imapId++, rs.getString("content"), rs.getBoolean("is_read")));
            }
            send("* " + messages.size() + " EXISTS");
            send("* FLAGS (\\Seen)");
            state = State.SELECTED;
            send(tag + " OK [READ-WRITE] SELECT completed");
        } catch (SQLException e) {
            monitor.log("Erreur DB (SELECT IMAP): " + e.getMessage());
            send(tag + " NO Database Error");
        }
    }

    private void cmdFETCH(String tag, String args) {
        if (state != State.SELECTED) { send(tag + " BAD Command not allowed now"); return; }
        String[] p  = args.split(" ");
        int      id = Integer.parseInt(p[0]);
        if (id < 1 || id > messages.size()) { send(tag + " NO Message not found"); return; }

        ImapDbEmail mail = messages.get(id - 1);
        if (args.toUpperCase().contains("FLAGS")) {
            String  flags = mail.isSeen ? "(\\Seen)" : "()";
            send("* " + id + " FETCH (FLAGS " + flags + ")");
        } else if (args.toUpperCase().contains("BODY[]")) {
            send("* " + id + " FETCH (BODY[] {" + mail.size + "}");
            for (String l : mail.content.split("\r\n|\n")) send(l);
            send(")");
            if (!mail.isSeen) {
                mail.isSeen = true;
                updateFlagInDB(mail.dbId, true);
            }
        }
        send(tag + " OK FETCH completed");
    }

    private void cmdSTORE(String tag, String args) {
        if (state != State.SELECTED) { send(tag + " BAD Command not allowed now"); return; }
        String[] p  = args.split(" ");
        int      id = Integer.parseInt(p[0]);
        ImapDbEmail mail = messages.get(id - 1);
        mail.isSeen = true;
        updateFlagInDB(mail.dbId, true);
        send("* " + id + " FETCH (FLAGS (\\Seen))");
        send(tag + " OK STORE completed");
    }

    private void cmdSEARCH(String tag, String args) {
        if (state != State.SELECTED) { send(tag + " BAD Command not allowed now"); return; }
        String keyword = args.replace("SUBJECT", "").replace("\"", "").trim();
        StringBuilder result = new StringBuilder();
        for (ImapDbEmail mail : messages) {
            if (mail.content.contains(keyword)) result.append(mail.imapId).append(" ");
        }
        send("* SEARCH " + result.toString().trim());
        send(tag + " OK SEARCH completed");
    }

    private void cmdLOGOUT(String tag) {
        send("* BYE IMAP4rev2 Server logging out");
        send(tag + " OK LOGOUT completed");
        state = State.LOGOUT;
    }

    private void send(String msg) {
        out.println(msg);
        monitor.log("Serveur -> " + msg);
    }

    private void updateFlagInDB(int dbId, boolean isRead) {
        String query = "UPDATE emails SET is_read = ? WHERE id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query)) {
            stmt.setBoolean(1, isRead);
            stmt.setInt(2, dbId);
            stmt.executeUpdate();
        } catch (SQLException e) { monitor.log("Erreur DB: " + e.getMessage()); }
    }
}

class ImapDbEmail {
    int dbId; int imapId; String content; long size; boolean isSeen;
    public ImapDbEmail(int dbId, int imapId, String content, boolean isSeen) {
        this.dbId = dbId; this.imapId = imapId; this.content = content; this.size = content.length(); this.isSeen = isSeen;
    }
}