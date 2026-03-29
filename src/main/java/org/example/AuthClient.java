package org.example;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/**
 * Utilisé par les clients mail (SMTP/POP3/IMAP) pour :
 * 1. S'authentifier auprès du AuthServer → obtenir un token
 * 2. Présenter ce token aux serveurs mail
 */
public class AuthClient {

    private String token    = null;
    private String username = null;

    private AuthService authService;

    public AuthClient() {
        try {
            Registry registry = LocateRegistry.getRegistry("localhost", AuthServer.RMI_PORT);
            authService = (AuthService) registry.lookup(AuthServer.SERVICE_NAME);
        } catch (Exception e) {
            System.err.println("[AuthClient] Connexion RMI échouée: " + e.getMessage());
        }
    }

    /**
     * Étape 1 du schéma : Client → AuthServer (username + password)
     * Retourne le token si succès, null sinon
     */
    public String login(String username, String password) {
        try {
            this.token    = authService.login(username, password);
            this.username = (token != null) ? username : null;
            return token;
        } catch (Exception e) {
            System.err.println("[AuthClient] Erreur login: " + e.getMessage());
            return null;
        }
    }

    public void logout() {
        try {
            if (token != null) {
                authService.logout(token);
                token    = null;
                username = null;
            }
        } catch (Exception e) {
            System.err.println("[AuthClient] Erreur logout: " + e.getMessage());
        }
    }

    public String getToken()    { return token; }
    public String getUsername() { return username; }
}