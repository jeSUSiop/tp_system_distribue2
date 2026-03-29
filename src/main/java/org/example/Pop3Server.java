package org.example;

import org.example.AuthService;
import org.example.RmiAuthClient;

import java.io.*;
import java.net.*;
import java.rmi.RemoteException;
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
                monitor.log("Événement : Nouvelle connexion - " + clientId
                        + " (" + clientSocket.getInetAddress() + ")");
                monitor.clientConnected();
                new Pop3Session(clientSocket, monitor, clientId).start();
            }
        } catch (IOException e) {
            if (isRunning) {
                monitor.log("Erreur Serveur: " + e.getMessage());
            }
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
    private File userDir;
    private List<File> emails;
    private boolean authenticated;
    private List<Boolean> deletionFlags;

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
                monitor.log("Système : " + clientId
                        + " déconnecté brusquement. Annulation des suppressions.");
            }
        } catch (IOException e) {
            monitor.log("Événement : Erreur de connexion avec "
                    + clientId + " - " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException e) { /* Ignore */ }
            monitor.clientDisconnected();
            monitor.log("Événement : Déconnexion de " + clientId);
        }
    }

    // ============================================================
    //  USER — original
    // ============================================================

    private void handleUser(String arg) {
        File dir = new File("mailserver/" + arg);
        if (dir.exists() && dir.isDirectory()) {
            username = arg;
            userDir  = dir;
            sendResponse("+OK User accepted");
        } else {
            sendResponse("-ERR User not found");
        }
    }

    // ============================================================
    //  PASS — accepte token OU mot de passe via RMI
    // ============================================================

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

            // Essai 1 : arg est un token
            String tokenUser = auth.checkToken(arg);
            if (tokenUser != null && tokenUser.equals(username)) {
                monitor.log("Système : " + clientId
                        + " authentifié via token pour " + username);
                authenticated = true;
            }
            // Essai 2 : arg est un mot de passe
            else if (auth.authenticate(username, arg)) {
                monitor.log("Système : " + clientId
                        + " authentifié via password pour " + username);
                authenticated = true;
            }
            else {
                sendResponse("-ERR Authentication failed");
                return;
            }
        } catch (RemoteException e) {
            monitor.log("Erreur RMI: " + e.getMessage());
            sendResponse("-ERR Service temporarily unavailable");
            return;
        }

        File[] files = userDir.listFiles();
        if (files == null) {
            emails = new ArrayList<>();
        } else {
            emails = new ArrayList<>(Arrays.asList(files));
        }
        deletionFlags = new ArrayList<>();
        for (int i = 0; i < emails.size(); i++) {
            deletionFlags.add(false);
        }
        sendResponse("+OK Password accepted");
    }

    // ============================================================
    //  STAT — original
    // ============================================================

    private void handleStat() {
        if (!authenticated) {
            sendResponse("-ERR Authentication required");
            return;
        }
        long size = emails.stream().mapToLong(File::length).sum();
        sendResponse("+OK " + emails.size() + " " + size);
    }

    // ============================================================
    //  LIST — original
    // ============================================================

    private void handleList() {
        if (!authenticated) {
            sendResponse("-ERR Authentication required");
            return;
        }
        sendResponse("+OK " + emails.size() + " messages");
        for (int i = 0; i < emails.size(); i++) {
            sendResponse((i + 1) + " " + emails.get(i).length());
        }
        sendResponse(".");
    }

    // ============================================================
    //  RETR — original
    // ============================================================

    private void handleRetr(String arg) {
        if (!authenticated) {
            sendResponse("-ERR Authentication required");
            return;
        }
        try {
            int index = Integer.parseInt(arg) - 1;
            if (index < 0 || index >= emails.size()) {
                sendResponse("-ERR No such message");
                return;
            }
            File emailFile = emails.get(index);
            sendResponse("+OK " + emailFile.length() + " octets");

            BufferedReader reader = new BufferedReader(new FileReader(emailFile));
            String line;
            while ((line = reader.readLine()) != null) {
                sendResponse(line);
            }
            sendResponse(".");
            reader.close();
        } catch (Exception e) {
            sendResponse("-ERR Invalid message number");
        }
    }

    // ============================================================
    //  DELE — original
    // ============================================================

    private void handleDele(String arg) {
        if (!authenticated) {
            sendResponse("-ERR Authentication required");
            return;
        }
        try {
            arg = arg.trim();
            int index = Integer.parseInt(arg) - 1;
            if (index < 0 || index >= emails.size()) {
                sendResponse("-ERR No such message");
                return;
            }
            if (deletionFlags.get(index)) {
                sendResponse("-ERR Message already marked for deletion");
                return;
            }
            deletionFlags.set(index, true);
            sendResponse("+OK Message marked for deletion");
        } catch (Exception e) {
            sendResponse("-ERR Invalid message number");
        }
    }

    // ============================================================
    //  RSET — original
    // ============================================================

    private void handleRset() {
        if (!authenticated) {
            sendResponse("-ERR Authentication required");
            return;
        }
        for (int i = 0; i < deletionFlags.size(); i++) {
            deletionFlags.set(i, false);
        }
        sendResponse("+OK Deletion marks reset");
    }

    // ============================================================
    //  QUIT — original
    // ============================================================

    private void handleQuit() {
        for (int i = deletionFlags.size() - 1; i >= 0; i--) {
            if (deletionFlags.get(i)) {
                File emailFile = emails.get(i);
                if (emailFile.delete()) {
                    monitor.log("Système : Email supprimé -> " + emailFile.getName());
                    emails.remove(i);
                    deletionFlags.remove(i);
                } else {
                    monitor.log("Système : Échec suppression -> " + emailFile.getName());
                }
            }
        }
        sendResponse("+OK POP3 server signing off");
    }
}