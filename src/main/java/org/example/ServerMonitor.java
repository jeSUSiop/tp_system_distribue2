package org.example;

public interface ServerMonitor {
    // Ajoute une ligne dans l'historique avec horodatage
    void log(String message);

    // Met à jour le compteur de clients
    void clientConnected();
    void clientDisconnected();
}