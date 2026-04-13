package org.example;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*") // Autorise votre page HTML à appeler l'API
public class ApiController {

    @Autowired
    private AuthRestService authService;

    @Autowired
    private MailRestService mailService;

    // 1. LOGIN : Récupère le Token RMI
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> credentials) {
        try {
            String user = credentials.get("username");
            String pass = credentials.get("password");
            String token = authService.login(user, pass);
            if (token != null) {
                return ResponseEntity.ok(Map.of("token", token, "username", user));
            }
            return ResponseEntity.status(401).body("Identifiants incorrects");
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Erreur RMI");
        }
    }

    // 2. GET EMAILS : Choix entre POP3 ou IMAP
    @GetMapping("/emails")
    public ResponseEntity<List<EmailDto>> getEmails(
            @RequestHeader("Authorization") String token,
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "pop3") String protocol) {

        String cleanToken = token.replace("Bearer ", "");
        List<EmailDto> emails;
        if ("imap".equalsIgnoreCase(protocol)) {
            emails = mailService.getEmailsImap(username, cleanToken);
        } else {
            emails = mailService.getEmailsPop3(username, cleanToken);
        }
        return ResponseEntity.ok(emails);
    }

    // 3. SEND EMAIL : Via SMTP
    @PostMapping("/emails")
    public ResponseEntity<?> sendEmail(
            @RequestHeader("Authorization") String token,
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, String> emailData) {

        String cleanToken = token.replace("Bearer ", "");
        boolean ok = mailService.sendEmail(
                username,
                cleanToken,
                emailData.get("to"),
                emailData.get("subject"),
                emailData.get("content")
        );
        return ok ? ResponseEntity.ok("Envoyé") : ResponseEntity.status(403).body("Échec envoi");
    }
}