package org.example;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class RmiAuthClient {

    private static AuthService service = null;

    public static AuthService getService() {
        if (service == null) {
            try {
                Registry registry = LocateRegistry.getRegistry(
                        "localhost", AuthServer.RMI_PORT);
                service = (AuthService) registry.lookup(AuthServer.SERVICE_NAME);
                System.out.println("[RmiAuthClient] Connecté au serveur RMI.");
            } catch (Exception e) {
                System.err.println("[RmiAuthClient] Connexion RMI échouée: " + e.getMessage());
                service = null;
            }
        }
        return service;
    }

    public static void reset() {
        service = null;
    }
}

//test_abdrrrahemen