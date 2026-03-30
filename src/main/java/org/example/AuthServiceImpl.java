package org.example;
import java.io.*;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.util.*;
import java.util.Base64;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;

public class AuthServiceImpl extends UnicastRemoteObject implements AuthService {

    private final Map<String, String> activeTokens = new HashMap<>();

    public AuthServiceImpl() throws RemoteException {
        super();
        System.out.println("[AuthServer] Connecté à la base de données MySQL.");
    }

    @Override
    public synchronized String login(String username, String password) throws RemoteException {
        if (authenticate(username, password)) {
            String token = UUID.randomUUID().toString();
            activeTokens.put(token, username);
            System.out.println("[AuthServer] Token généré pour " + username + " : " + token);
            return token;
        }
        return null;
    }

    @Override
    public synchronized String checkToken(String token) throws RemoteException {
        return activeTokens.get(token);
    }

    @Override
    public synchronized void logout(String token) throws RemoteException {
        activeTokens.remove(token);
    }

    @Override
    public synchronized boolean authenticate(String username, String password) throws RemoteException {
        String query = "{CALL authenticateuser(?, ?)}";
        try (Connection conn = DatabaseConfig.getConnection();
             CallableStatement stmt = conn.prepareCall(query)) {

            stmt.setString(1, username);
            stmt.setString(2, hash(password));
            ResultSet rs = stmt.executeQuery();
            return rs.next(); // Returns true if a match is found

        } catch (SQLException e) {
            System.err.println("[AuthServer] Erreur DB (authenticate): " + e.getMessage());
            return false;
        }
    }

    @Override
    public synchronized boolean createUser(String username, String password) throws RemoteException {
        if (userExists(username)) return false;

        String query = "INSERT INTO users (username, password_hash) VALUES (?, ?)";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query)) {

            stmt.setString(1, username);
            stmt.setString(2, hash(password));
            stmt.executeUpdate();
            System.out.println("[AuthServer] Utilisateur créé : " + username);
            return true;

        } catch (SQLException e) {
            System.err.println("[AuthServer] Erreur DB (createUser): " + e.getMessage());
            return false;
        }
    }

    @Override
    public synchronized boolean updateUser(String username, String newPassword) throws RemoteException {
        String query = "{CALL updatepassword(?, ?)}";
        try (Connection conn = DatabaseConfig.getConnection();
             CallableStatement stmt = conn.prepareCall(query)) {

            stmt.setString(1, username);
            stmt.setString(2, hash(newPassword));
            int rows = stmt.executeUpdate();
            return rows > 0;

        } catch (SQLException e) {
            System.err.println("[AuthServer] Erreur DB (updateUser): " + e.getMessage());
            return false;
        }
    }

    @Override
    public synchronized boolean deleteUser(String username) throws RemoteException {
        String query = "DELETE FROM users WHERE username = ?";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query)) {

            stmt.setString(1, username);
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                activeTokens.entrySet().removeIf(e -> e.getValue().equals(username));
                System.out.println("[AuthServer] Utilisateur supprimé : " + username);
                return true;
            }
            return false;
        } catch (SQLException e) {
            System.err.println("[AuthServer] Erreur DB (deleteUser): " + e.getMessage());
            return false;
        }
    }

    @Override
    public synchronized boolean userExists(String username) throws RemoteException {
        String query = "SELECT id FROM users WHERE username = ?";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query)) {

            stmt.setString(1, username);
            ResultSet rs = stmt.executeQuery();
            return rs.next();

        } catch (SQLException e) {
            System.err.println("[AuthServer] Erreur DB (userExists): " + e.getMessage());
            return false;
        }
    }

    private String hash(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(password.getBytes("UTF-8"));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception e) {
            return password;
        }
    }
}