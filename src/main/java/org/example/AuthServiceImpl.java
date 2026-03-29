package org.example;
import java.io.*;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.util.*;
import java.util.Base64;

public class AuthServiceImpl extends UnicastRemoteObject implements AuthService {

    private static final String USERS_FILE = "users.properties";
    private final Properties users = new Properties();

    // Token → Username (tokens actifs en mémoire)
    private final Map<String, String> activeTokens = new HashMap<>();

    public AuthServiceImpl() throws RemoteException {
        super();
        loadUsers();
    }

    // ============================================================
    //  Login : vérifie credentials → génère token
    // ============================================================

    @Override
    public synchronized String login(String username, String password)
            throws RemoteException {
        String stored = users.getProperty(username);
        if (stored == null || !stored.equals(hash(password))) {
            return null; // credentials invalides
        }
        // Générer un token unique
        String token = UUID.randomUUID().toString();
        activeTokens.put(token, username);
        System.out.println("[AuthServer] Token généré pour " + username + " : " + token);
        return token;
    }

    // ============================================================
    //  Check Token : vérifie token → retourne username
    // ============================================================

    @Override
    public synchronized String checkToken(String token) throws RemoteException {
        String username = activeTokens.get(token);
        if (username != null) {
            System.out.println("[AuthServer] Token valide pour : " + username);
        } else {
            System.out.println("[AuthServer] Token invalide : " + token);
        }
        return username; // null si token invalide
    }

    // ============================================================
    //  Logout : invalide le token
    // ============================================================

    @Override
    public synchronized void logout(String token) throws RemoteException {
        String username = activeTokens.remove(token);
        if (username != null) {
            System.out.println("[AuthServer] Token invalidé pour : " + username);
        }
    }

    // ============================================================
    //  Authenticate simple (sans token)
    // ============================================================

    @Override
    public synchronized boolean authenticate(String username, String password)
            throws RemoteException {
        String stored = users.getProperty(username);
        if (stored == null) return false;
        return stored.equals(hash(password));
    }

    // ============================================================
    //  Gestion des comptes
    // ============================================================

    @Override
    public synchronized boolean createUser(String username, String password)
            throws RemoteException {
        if (users.containsKey(username)) return false;
        users.setProperty(username, hash(password));
        new File("mailserver/" + username).mkdirs();
        saveUsers();
        System.out.println("[AuthServer] Utilisateur créé : " + username);
        return true;
    }

    @Override
    public synchronized boolean updateUser(String username, String newPassword)
            throws RemoteException {
        if (!users.containsKey(username)) return false;
        users.setProperty(username, hash(newPassword));
        saveUsers();
        return true;
    }

    @Override
    public synchronized boolean deleteUser(String username) throws RemoteException {
        if (!users.containsKey(username)) return false;
        users.remove(username);
        // Invalider tous les tokens de cet utilisateur
        activeTokens.entrySet().removeIf(e -> e.getValue().equals(username));
        saveUsers();
        System.out.println("[AuthServer] Utilisateur supprimé : " + username);
        return true;
    }

    @Override
    public synchronized boolean userExists(String username) throws RemoteException {
        return users.containsKey(username);
    }

    // ============================================================
    //  Persistance
    // ============================================================

    private void loadUsers() {
        File f = new File(USERS_FILE);
        if (!f.exists()) return;
        try (FileInputStream fis = new FileInputStream(f)) {
            users.load(fis);
            System.out.println("[AuthServer] " + users.size() + " utilisateur(s) chargé(s).");
        } catch (IOException e) {
            System.err.println("[AuthServer] Erreur lecture: " + e.getMessage());
        }
    }

    private void saveUsers() {
        try (FileOutputStream fos = new FileOutputStream(USERS_FILE)) {
            users.store(fos, "Auth Server — Comptes utilisateurs");
        } catch (IOException e) {
            System.err.println("[AuthServer] Erreur écriture: " + e.getMessage());
        }
    }

    private String hash(String password) {
        try {
            MessageDigest md     = MessageDigest.getInstance("SHA-256");
            byte[]        digest = md.digest(password.getBytes("UTF-8"));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception e) {
            return password;
        }
    }
}