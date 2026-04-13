package org.example; // Modifiez ce package si nécessaire pour correspondre à votre structure

import org.springframework.stereotype.Service;
import java.io.*;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

@Service
public class MailRestService {

    // --- ENVOI VIA SMTP (Port 2525) ---
    public boolean sendEmail(String sender, String token, String to, String subject, String content) {
        try (Socket socket = new Socket("localhost", 25);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            in.readLine(); // Lire le message 220
            out.println("HELO web-api"); in.readLine();

            // Authentification avec le Token
            out.println("AUTH TOKEN " + token);
            if (!in.readLine().startsWith("235")) return false;

            out.println("MAIL FROM:<" + sender + ">"); in.readLine();
            out.println("RCPT TO:<" + to + ">"); in.readLine();
            out.println("DATA"); in.readLine();

            // Formatage de l'email
            out.println("Subject: " + subject + "\r\n\r\n" + content + "\r\n.");
            in.readLine();

            out.println("QUIT");
            return true;
        } catch (Exception e) {
            System.err.println("Erreur SMTP : " + e.getMessage());
            return false;
        }
    }

    // --- LECTURE VIA POP3 (Port 1110) ---
    public List<EmailDto> getEmailsPop3(String username, String token) {
        List<EmailDto> emails = new ArrayList<>();
        try (Socket socket = new Socket("localhost", 110);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            in.readLine(); // +OK
            out.println("USER " + username); in.readLine();

            out.println("PASS " + token);
            if (!in.readLine().startsWith("+OK")) return emails;

            out.println("STAT");
            String stat = in.readLine();
            if (stat.startsWith("+OK")) {
                int count = Integer.parseInt(stat.split(" ")[1]);
                for (int i = 1; i <= count; i++) {
                    out.println("RETR " + i);
                    in.readLine(); // +OK

                    StringBuilder contentBuilder = new StringBuilder();
                    String subject = "Sans sujet";
                    String line;
                    while (!(line = in.readLine()).equals(".")) {
                        if (line.toUpperCase().startsWith("SUBJECT:")) {
                            subject = line.substring(8).trim();
                        } else {
                            contentBuilder.append(line).append("\n");
                        }
                    }
                    emails.add(new EmailDto(i, subject, contentBuilder.toString().trim()));
                }
            }
            out.println("QUIT");
        } catch (Exception e) {
            System.err.println("Erreur POP3 : " + e.getMessage());
        }
        return emails;
    }

    public List<EmailDto> getEmailsImap(String username, String token) {
        List<EmailDto> emails = new ArrayList<>();
        try (Socket socket = new Socket("localhost", 1430);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            in.readLine(); // * OK IMAP4rev2

            out.println("a1 LOGIN " + username + " " + token);
            String resp;
            while ((resp = in.readLine()) != null) if (resp.startsWith("a1 ")) break;
            if (resp == null || !resp.contains("OK")) return emails;

            out.println("a2 SELECT INBOX");
            int count = 0;
            while ((resp = in.readLine()) != null) {
                if (resp.contains("EXISTS")) count = Integer.parseInt(resp.split(" ")[1]);
                if (resp.startsWith("a2 ")) break;
            }

            for (int i = 1; i <= count; i++) {
                out.println("a3 FETCH " + i + " BODY[]");
                StringBuilder contentBuilder = new StringBuilder();
                String subject = "Sans sujet";
                boolean reading = false;

                while ((resp = in.readLine()) != null) {
                    if (resp.startsWith("* " + i + " FETCH")) { reading = true; continue; }
                    if (resp.equals(")")) reading = false;
                    else if (reading) {
                        if (resp.toUpperCase().startsWith("SUBJECT:")) subject = resp.substring(8).trim();
                        else contentBuilder.append(resp).append("\n");
                    }
                    if (resp.startsWith("a3 ")) break;
                }
                emails.add(new EmailDto(i, subject, contentBuilder.toString().trim()));
            }
            out.println("a4 LOGOUT");
        } catch (Exception e) {
            System.err.println("Erreur IMAP : " + e.getMessage());
        }
        return emails;
    }

    // --- SUPPRESSION VIA POP3 ---
    public boolean deleteEmail(String username, String token, int id) {
        try (Socket socket = new Socket("localhost", 1110);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true)) {

            in.readLine();
            out.println("USER " + username); in.readLine();
            out.println("PASS " + token);
            if (!in.readLine().startsWith("+OK")) return false;

            out.println("DELE " + id); in.readLine();
            out.println("QUIT"); in.readLine();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}