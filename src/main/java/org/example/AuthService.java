package org.example;

import java.rmi.Remote;
import java.rmi.RemoteException;

public interface AuthService extends Remote {

    // Authentification classique
    boolean authenticate(String username, String password) throws RemoteException;

    // Génère et retourne un token si credentials valides, null sinon
    String login(String username, String password) throws RemoteException;

    // Vérifie qu'un token est valide et retourne le username associé, null sinon
    String checkToken(String token) throws RemoteException;

    // Invalide un token (logout)
    void logout(String token) throws RemoteException;

    // Gestion des comptes
    boolean createUser(String username, String password) throws RemoteException;
    boolean updateUser(String username, String newPassword) throws RemoteException;
    boolean deleteUser(String username) throws RemoteException;
    boolean userExists(String username) throws RemoteException;
}