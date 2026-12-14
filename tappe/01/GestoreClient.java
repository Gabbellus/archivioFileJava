import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class GestoreClient extends Thread {

    private Socket socket;
    private File dirDocumenti;

    public GestoreClient(Socket socket, File dirDocumenti) {
        this.socket = socket;
        this.dirDocumenti = dirDocumenti;
    }

    @Override
    public void run() {
        try (Socket s = this.socket) {
            gestisci();
        } catch (IOException e) {
            System.err.println("Errore connessione: " + e.getMessage());
        }
    }

    private void gestisci() throws IOException {
        BufferedReader in = new BufferedReader(
            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        PrintWriter out = new PrintWriter(
            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

        String primaRiga = in.readLine();
        if (primaRiga == null) {
            return;
        }
        System.out.println(primaRiga);

        String pulita = primaRiga.trim();
        if (pulita.isEmpty()) {
            out.println("ERR_SINTASSI");
            out.println();
            return;
        }

        String[] parti = pulita.split("\\s+");
        if (!parti[0].equals("APRI")) {
            out.println("ERR_COMANDO");
            out.println();
            return;
        }

        if (parti.length != 2 || !nomeValido(parti[1])) {
            out.println("ERR_SINTASSI");
            out.println();
            return;
        }

        File file = new File(dirDocumenti, parti[1]);
        if (!file.isFile()) {
            out.println("ERR_INESISTENTE");
            out.println();
            return;
        }

        boolean statoInviato = false;
        try (BufferedReader lettore = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            out.println("OK_DOCUMENTO");
            out.println();
            statoInviato = true;
            String riga;
            while ((riga = lettore.readLine()) != null) {
                out.println(riga);
            }
        } catch (IOException e) {
            if (!statoInviato) {
                out.println("ERR_LETTURA");
                out.println();
            } else {
                System.err.println("Errore lettura durante invio: " + e.getMessage());
            }
        }
    }

    private boolean nomeValido(String nome) {
        if (!nome.endsWith(".txt") || nome.length() <= 4) {
            return false;
        }
        if (nome.contains("/") || nome.contains("\\") || nome.contains("..")) {
            return false;
        }
        return true;
    }
}