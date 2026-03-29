package org.example;


import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

public class AuthAdminClient extends JFrame {

    private AuthService authService;

    private JTextField    usernameField;
    private JPasswordField passwordField;
    private JTextArea     logArea;

    public AuthAdminClient() {
        super("Administration des Comptes — RMI");
        connectToServer();
        buildUI();
    }

    // ============================================================
    //  Connexion RMI
    // ============================================================

    private void connectToServer() {
        try {
            Registry    registry = LocateRegistry.getRegistry("localhost", AuthServer.RMI_PORT);
            authService = (AuthService) registry.lookup(AuthServer.SERVICE_NAME);
            JOptionPane.showMessageDialog(null,
                    "Connecté au serveur RMI avec succès.",
                    "Connexion", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(null,
                    "Impossible de se connecter au serveur RMI :\n" + e.getMessage(),
                    "Erreur de connexion", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    // ============================================================
    //  Interface Swing
    // ============================================================

    private void buildUI() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(550, 450);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout(10, 10));

        // --- Titre ---
        JLabel title = new JLabel("Gestion des Utilisateurs", SwingConstants.CENTER);
        title.setFont(new Font("Arial", Font.BOLD, 18));
        title.setBorder(new EmptyBorder(10, 0, 0, 0));
        add(title, BorderLayout.NORTH);

        // --- Formulaire ---
        JPanel form = new JPanel(new GridLayout(2, 2, 8, 8));
        form.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Informations utilisateur"),
                new EmptyBorder(5, 10, 10, 10)));

        form.add(new JLabel("Nom d'utilisateur :"));
        usernameField = new JTextField();
        form.add(usernameField);

        form.add(new JLabel("Mot de passe :"));
        passwordField = new JPasswordField();
        form.add(passwordField);

        // --- Boutons ---
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 10));

        JButton addBtn    = new JButton("➕ Ajouter");
        JButton updateBtn = new JButton("✏️ Modifier");
        JButton deleteBtn = new JButton("🗑️ Supprimer");
        JButton checkBtn  = new JButton("🔍 Vérifier");

        addBtn.setPreferredSize(new Dimension(130, 35));
        updateBtn.setPreferredSize(new Dimension(130, 35));
        deleteBtn.setPreferredSize(new Dimension(130, 35));
        checkBtn.setPreferredSize(new Dimension(130, 35));

        buttons.add(addBtn);
        buttons.add(updateBtn);
        buttons.add(deleteBtn);
        buttons.add(checkBtn);

        // --- Centre : formulaire + boutons ---
        JPanel center = new JPanel(new BorderLayout());
        center.add(form,    BorderLayout.NORTH);
        center.add(buttons, BorderLayout.CENTER);

        // --- Log ---
        logArea = new JTextArea(10, 40);
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        logArea.setBackground(new Color(30, 30, 30));
        logArea.setForeground(new Color(0, 220, 100));

        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBorder(BorderFactory.createTitledBorder("Journal des opérations"));
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);

        add(center,   BorderLayout.CENTER);
        add(logPanel, BorderLayout.SOUTH);

        // ============================================================
        //  Actions des boutons
        // ============================================================

        // Ajouter
        addBtn.addActionListener(e -> {
            String u = usernameField.getText().trim();
            String p = new String(passwordField.getPassword()).trim();
            if (u.isEmpty() || p.isEmpty()) {
                log("[ERREUR] Veuillez remplir tous les champs.");
                return;
            }
            try {
                boolean ok = authService.createUser(u, p);
                log(ok
                        ? "[OK] Utilisateur créé avec succès : " + u
                        : "[ERREUR] L'utilisateur existe déjà : " + u);
            } catch (Exception ex) {
                log("[RMI ERROR] " + ex.getMessage());
            }
        });

        // Modifier
        updateBtn.addActionListener(e -> {
            String u = usernameField.getText().trim();
            String p = new String(passwordField.getPassword()).trim();
            if (u.isEmpty() || p.isEmpty()) {
                log("[ERREUR] Veuillez remplir tous les champs.");
                return;
            }
            try {
                boolean ok = authService.updateUser(u, p);
                log(ok
                        ? "[OK] Mot de passe mis à jour : " + u
                        : "[ERREUR] Utilisateur introuvable : " + u);
            } catch (Exception ex) {
                log("[RMI ERROR] " + ex.getMessage());
            }
        });

        // Supprimer
        deleteBtn.addActionListener(e -> {
            String u = usernameField.getText().trim();
            if (u.isEmpty()) {
                log("[ERREUR] Veuillez saisir un nom d'utilisateur.");
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(this,
                    "Confirmer la suppression de l'utilisateur : " + u + " ?",
                    "Confirmation", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (confirm == JOptionPane.YES_OPTION) {
                try {
                    boolean ok = authService.deleteUser(u);
                    log(ok
                            ? "[OK] Utilisateur supprimé : " + u
                            : "[ERREUR] Utilisateur introuvable : " + u);
                } catch (Exception ex) {
                    log("[RMI ERROR] " + ex.getMessage());
                }
            }
        });

        // Vérifier existence
        checkBtn.addActionListener(e -> {
            String u = usernameField.getText().trim();
            if (u.isEmpty()) {
                log("[ERREUR] Veuillez saisir un nom d'utilisateur.");
                return;
            }
            try {
                boolean exists = authService.userExists(u);
                log(exists
                        ? "[INFO] L'utilisateur existe : " + u
                        : "[INFO] L'utilisateur n'existe pas : " + u);
            } catch (Exception ex) {
                log("[RMI ERROR] " + ex.getMessage());
            }
        });

        setVisible(true);
    }

    // ============================================================
    //  Utilitaire log
    // ============================================================

    private void log(String msg) {
        logArea.append(msg + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    // ============================================================
    //  Main
    // ============================================================

    public static void main(String[] args) {
        SwingUtilities.invokeLater(AuthAdminClient::new);
    }
}
