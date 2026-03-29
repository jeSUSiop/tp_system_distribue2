package org.example;


import org.example.AuthClient;

public class TestToken {
    public static void main(String[] args) {
        AuthClient clientAlice = new AuthClient();
        String tokenAlice = clientAlice.login("hmida", "1234");
        System.out.println("bob hmida : " + tokenAlice);


    }
}

