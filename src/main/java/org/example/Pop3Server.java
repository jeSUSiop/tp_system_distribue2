package org.example;

import java.io.*;
import java.net.*;
import java.rmi.RemoteException;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

public class Pop3Server extends Thread {
    private int port;
    private ServerMonitor monitor;
    private ServerSocket serverSocket;
    private volatile boolean isRunning = false;
    private int clientCounter = 0;

    public Pop3Server(int port, ServerMonitor monitor) {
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
                new Pop3Session(clientSocket, monitor, clientId).start();
            }
        } catch (IOException e) {
            if (isRunning) monitor.log("Erreur Serveur: " + e.getMessage());
        }
    }
}

class Pop3Session extends Thread {
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private ServerMonitor monitor;
    private String clientId;

    private String username;
    private boolean authenticated;
    private List<DbEmail> emails;

    public Pop3Session(Socket socket, ServerMonitor monitor, String clientId) {
        this.socket        = socket;
        this.monitor       = monitor;
        this.clientId      = clientId;
        this.authenticated = false;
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

            sendResponse("+OK POP3 server ready");

            String line;
            while ((line = in.readLine()) != null) {
                monitor.log(clientId + " -> " + line);

                String[] parts    = line.split(" ", 2);
                String   command  = parts[0].toUpperCase();
                String   argument = parts.length > 1 ? parts[1] : "";

                switch (command) {
                    case "USER": handleUser(argument); break;
                    case "PASS": handlePass(argument); break;
                    case "STAT": handleStat();         break;
                    case "LIST": handleList();         break;
                    case "RETR": handleRetr(argument); break;
                    case "DELE": handleDele(argument); break;
                    case "RSET": handleRset();         break;
                    case "QUIT": handleQuit(); return;
                    default: sendResponse("-ERR Unknown command"); break;
                }
            }

            if (authenticated) {
                monitor.log("Système : " + clientId + " déconnecté brusquement.");
            }
        } catch (IOException e) {
            monitor.log("Événement : Erreur de connexion avec " + clientId + " - " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException e) { /* Ignore */ }
            monitor.clientDisconnected();
            monitor.log("Événement : Déconnexion de " + clientId);
        }
    }

    private void handleUser(String arg) {
        try {
            AuthService auth = RmiAuthClient.getService();
            // On vérifie immédiatement via RMI/MySQL si l'utilisateur existe vraiment
            if (auth != null && auth.userExists(arg)) {
                username = arg;
                sendResponse("+OK User accepted");
            } else {
                sendResponse("-ERR User not found in database");
            }
        } catch (Exception e) {
            monitor.log("Erreur RMI: " + e.getMessage());
            sendResponse("-ERR Auth service temporarily unavailable");
        }
    }

    private void handlePass(String arg) {
        if (username == null) {
            sendResponse("-ERR USER required first");
            return;
        }
        try {
            AuthService auth = RmiAuthClient.getService();
            if (auth == null) {
                sendResponse("-ERR Auth service unavailable");
                return;
            }

            // ARCHITECTURE STRICTE : Vérification exclusive du Token
            String tokenUser = auth.checkToken(arg);
            if (tokenUser != null && tokenUser.equals(username)) {
                authenticated = true;
                monitor.log("Système : " + clientId + " authentifié via Token pour " + username);
            } else {
                sendResponse("-ERR Invalid token. Password login disabled.");
                return;
            }
        } catch (RemoteException e) {
            monitor.log("Erreur RMI: " + e.getMessage());
            sendResponse("-ERR Service temporarily unavailable");
            return;
        }

        // Chargement MySQL
        emails = new ArrayList<>();
        String query = "{CALL fetchemails(?)}";
        try (Connection conn = DatabaseConfig.getConnection();
             CallableStatement stmt = conn.prepareCall(query)) {
            stmt.setString(1, username);
            ResultSet rs = stmt.executeQuery();
            while (rs.next()) {
                emails.add(new DbEmail(rs.getInt("id"), rs.getString("content")));
            }
            sendResponse("+OK Token accepted. " + emails.size() + " messages ready.");
        } catch (SQLException e) {
            monitor.log("Erreur DB: " + e.getMessage());
            sendResponse("-ERR Database error");
        }
    }

    // ... (Le reste des méthodes handleStat, handleList, handleRetr, handleDele, handleRset, handleQuit sont identiques à l'étape précédente) ...
    private void handleStat() {
        if (!authenticated) { sendResponse("-ERR Authentication required"); return; }
        long size = emails.stream().filter(e -> !e.markedForDeletion).mapToLong(e -> e.size).sum();
        long count = emails.stream().filter(e -> !e.markedForDeletion).count();
        sendResponse("+OK " + count + " " + size);
    }

    private void handleList() {
        if (!authenticated) { sendResponse("-ERR Authentication required"); return; }
        sendResponse("+OK messages:");
        for (int i = 0; i < emails.size(); i++) {
            if (!emails.get(i).markedForDeletion) {
                sendResponse((i + 1) + " " + emails.get(i).size);
            }
        }
        sendResponse(".");
    }

    private void handleRetr(String arg) {
        if (!authenticated) { sendResponse("-ERR Authentication required"); return; }
        try {
            int index = Integer.parseInt(arg) - 1;
            DbEmail email = emails.get(index);
            if (email.markedForDeletion) { sendResponse("-ERR Message deleted"); return; }
            sendResponse("+OK " + email.size + " octets");
            for (String line : email.content.split("\r\n|\n")) sendResponse(line);
            sendResponse(".");
        } catch (Exception e) { sendResponse("-ERR Invalid message number"); }
    }

    private void handleDele(String arg) {
        if (!authenticated) { sendResponse("-ERR Authentication required"); return; }
        try {
            int index = Integer.parseInt(arg.trim()) - 1;
            emails.get(index).markedForDeletion = true;
            sendResponse("+OK Message marked for deletion");
        } catch (Exception e) { sendResponse("-ERR Invalid message number"); }
    }

    private void handleRset() {
        if (!authenticated) { sendResponse("-ERR Authentication required"); return; }
        for (DbEmail e : emails) e.markedForDeletion = false;
        sendResponse("+OK Deletion marks reset");
    }

    private void handleQuit() {
        if (authenticated) {
            String query = "{CALL deleteemail(?)}";
            try (Connection conn = DatabaseConfig.getConnection();
                 CallableStatement stmt = conn.prepareCall(query)) {
                for (DbEmail email : emails) {
                    if (email.markedForDeletion) {
                        stmt.setInt(1, email.id);
                        stmt.executeUpdate();
                    }
                }
            } catch (SQLException e) { monitor.log("Erreur DB: " + e.getMessage()); }
        }
        sendResponse("+OK POP3 server signing off");
    }
}

class DbEmail {
    int id; String content; long size; boolean markedForDeletion = false;
    public DbEmail(int id, String content) { this.id = id; this.content = content; this.size = content.length(); }
}