package org.example;

import org.example.AuthService;
import org.example.RmiAuthClient;




import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.rmi.RemoteException;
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
                monitor.log("Événement : Nouvelle connexion - " + clientId
                        + " (" + clientSocket.getInetAddress() + ")");
                monitor.clientConnected();
                new ImapSession(clientSocket, monitor, clientId).start();
            }
        } catch (IOException e) {
            if (isRunning) {
                monitor.log("Erreur Serveur: " + e.getMessage());
            }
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
    private File mailboxDir;
    private List<File> messages = new ArrayList<>();
    private Map<Integer, Boolean> seenFlags = new HashMap<>();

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
            monitor.log("Événement : Erreur de connexion avec "
                    + clientId + " - " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException e) { /* Ignore */ }
            monitor.clientDisconnected();
            monitor.log("Événement : Déconnexion de " + clientId);
        }
    }

    // ============================================================
    //  LOGIN — accepte token OU mot de passe via RMI
    //  commande : A1 LOGIN username <token_ou_password>
    // ============================================================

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

        String user        = p[0];
        String passOrToken = p[1];

        try {
            AuthService auth = RmiAuthClient.getService();
            if (auth == null) {
                send(tag + " NO Auth service unavailable");
                return;
            }

            // Essai 1 : passOrToken est un token
            String tokenUser = auth.checkToken(passOrToken);
            if (tokenUser != null && tokenUser.equals(user)) {
                monitor.log("Système : " + clientId
                        + " authentifié via token pour " + user);
            }
            // Essai 2 : passOrToken est un mot de passe
            else if (!auth.authenticate(user, passOrToken)) {
                send(tag + " NO Authentication failed");
                return;
            } else {
                monitor.log("Système : " + clientId
                        + " authentifié via password pour " + user);
            }

        } catch (RemoteException e) {
            monitor.log("Erreur RMI: " + e.getMessage());
            send(tag + " NO Service temporarily unavailable");
            return;
        }

        username   = user;
        mailboxDir = new File("mailserver/" + username);
        mailboxDir.mkdirs();
        state = State.AUTHENTICATED;
        send(tag + " OK LOGIN completed");
    }

    // ============================================================
    //  SELECT — original
    // ============================================================

    private void cmdSELECT(String tag, String mailbox) {
        if (state != State.AUTHENTICATED) {
            send(tag + " BAD Command not allowed now");
            return;
        }
        if (!mailbox.equalsIgnoreCase("INBOX")) {
            send(tag + " NO Mailbox does not exist");
            return;
        }

        File[] files = mailboxDir.listFiles((d, name) -> name.endsWith(".txt"));
        if (files == null) files = new File[0];

        messages = Arrays.asList(files);
        seenFlags.clear();
        for (int i = 0; i < messages.size(); i++) {
            seenFlags.put(i + 1, false);
        }

        send("* " + messages.size() + " EXISTS");
        send("* FLAGS (\\Seen)");
        state = State.SELECTED;
        send(tag + " OK [READ-WRITE] SELECT completed");
    }

    // ============================================================
    //  FETCH — original
    // ============================================================

    private void cmdFETCH(String tag, String args) throws Exception {
        if (state != State.SELECTED) {
            send(tag + " BAD Command not allowed now");
            return;
        }
        String[] p  = args.split(" ");
        int      id = Integer.parseInt(p[0]);

        if (id < 1 || id > messages.size()) {
            send(tag + " NO Message not found");
            return;
        }

        File mail = messages.get(id - 1);

        if (args.toUpperCase().contains("FLAGS")) {
            boolean seen  = seenFlags.get(id);
            String  flags = seen ? "(\\Seen)" : "()";
            send("* " + id + " FETCH (FLAGS " + flags + ")");
        } else if (args.toUpperCase().contains("BODY[]")) {
            List<String> lines = Files.readAllLines(mail.toPath());
            send("* " + id + " FETCH (BODY[] {" + mail.length() + "}");
            for (String l : lines) send(l);
            send(")");
            seenFlags.put(id, true);
        }

        send(tag + " OK FETCH completed");
    }

    // ============================================================
    //  STORE — original
    // ============================================================

    private void cmdSTORE(String tag, String args) {
        if (state != State.SELECTED) {
            send(tag + " BAD Command not allowed now");
            return;
        }
        String[] p  = args.split(" ");
        int      id = Integer.parseInt(p[0]);
        seenFlags.put(id, true);

        send("* " + id + " FETCH (FLAGS (\\Seen))");
        send(tag + " OK STORE completed");
    }

    // ============================================================
    //  SEARCH — original
    // ============================================================

    private void cmdSEARCH(String tag, String args) throws Exception {
        if (state != State.SELECTED) {
            send(tag + " BAD Command not allowed now");
            return;
        }
        String        keyword = args.replace("SUBJECT", "").replace("\"", "").trim();
        StringBuilder result  = new StringBuilder();

        for (int i = 0; i < messages.size(); i++) {
            String content = Files.readString(messages.get(i).toPath());
            if (content.contains(keyword)) result.append(i + 1).append(" ");
        }

        send("* SEARCH " + result.toString().trim());
        send(tag + " OK SEARCH completed");
    }

    // ============================================================
    //  LOGOUT — original
    // ============================================================

    private void cmdLOGOUT(String tag) {
        send("* BYE IMAP4rev2 Server logging out");
        send(tag + " OK LOGOUT completed");
        state = State.LOGOUT;
    }

    // ============================================================
    //  Utilitaire — original
    // ============================================================

    private void send(String msg) {
        out.println(msg);
        monitor.log("Serveur -> " + msg);
    }
}