package org.example;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class AuthServer {

    public static final int    RMI_PORT     = 1099;
    public static final String SERVICE_NAME = "AuthService";

    public static void main(String[] args) {
        try {
            Registry registry = LocateRegistry.createRegistry(RMI_PORT);

            AuthServiceImpl service = new AuthServiceImpl();
            registry.rebind(SERVICE_NAME, service);

            System.out.println("[AuthServer] Serveur RMI démarré sur le port " + RMI_PORT);
            System.out.println("[AuthServer] Service enregistré sous : " + SERVICE_NAME);
            System.out.println("[AuthServer] En attente de connexions...");

        } catch (Exception e) {
            System.err.println("[AuthServer] Erreur démarrage: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
