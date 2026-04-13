package org.example;



import org.example.AuthService;
import org.springframework.stereotype.Service;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

@Service
public class AuthRestService {
    private AuthService rmiService;

    public AuthRestService() {
        try {
            Registry registry = LocateRegistry.getRegistry("localhost", 1099);
            rmiService = (AuthService) registry.lookup("AuthService");
            System.out.println("[API REST] Connecté au serveur RMI !");
        } catch (Exception e) {
            System.err.println("Impossible de connecter l'API au RMI: " + e.getMessage());
        }
    }

    public String login(String username, String password) throws Exception {
        return rmiService.login(username, password); // Retourne le Token
    }

    public void logout(String token) throws Exception {
        rmiService.logout(token);
    }

    public boolean changePassword(String username, String newPassword) throws Exception {
        return rmiService.updateUser(username, newPassword);
    }
}