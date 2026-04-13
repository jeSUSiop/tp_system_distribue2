package org.example;

public class TestToken {
    public static void main(String[] args) {
        AuthClient client = new AuthClient();
        // Le client envoie Username/Password au serveur Auth
        String token = client.login("ayoub", "1234");

        System.out.println("=========================================");
        System.out.println("TOKEN REÇU : " + token);
        System.out.println("Copiez ce token pour l'utiliser dans POP3/IMAP !");
        System.out.println("=========================================");
    }
}