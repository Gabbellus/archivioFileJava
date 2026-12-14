import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class GestoreClient extends Thread {

    private static final String[][] TIPI = {
        {"txt", "text/plain; charset=utf-8"},
        {"md",  "text/markdown; charset=utf-8"},
        {"csv", "text/csv; charset=utf-8"}
    };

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
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Richiesta vuota.");
            return;
        }

        String[] parti = pulita.split("\\s+");
        if (parti.length != 3) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "La richiesta deve avere tre parti.");
            return;
        }

        String comando = parti[0];
        String risorsa = parti[1];
        String versione = parti[2];

        if (!risorsa.startsWith("/") || !versione.startsWith("ARCH/")) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Risorsa o versione non valida.");
            return;
        }

        if (!versione.equals("ARCH/1.0")) {
            inviaRisposta(out, 505, "Version Not Supported", "text/plain; charset=utf-8", "Versione non supportata.");
            return;
        }

        if (!comando.equals("LEGGI")) {
            inviaRisposta(out, 501, "Not Implemented", "text/plain; charset=utf-8", "Comando non supportato.");
            return;
        }

        String nomeFile = risorsa.substring(1);
        if (!nomeValido(nomeFile)) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Nome file non ammesso.");
            return;
        }

        File fileTrovato = null;
        String mimeTrovato = null;
        for (int i = 0; i < TIPI.length; i++) {
            File f = new File(dirDocumenti, nomeFile + "." + TIPI[i][0]);
            if (f.isFile()) {
                fileTrovato = f;
                mimeTrovato = TIPI[i][1];
                break;
            }
        }

        if (fileTrovato == null) {
            inviaRisposta(out, 404, "Not Found", "text/plain; charset=utf-8",
                    "Il file \"" + nomeFile + "\" non esiste.");
            return;
        }

        try {
            byte[] dati = Files.readAllBytes(fileTrovato.toPath());
            String contenuto = new String(dati, StandardCharsets.UTF_8);
            inviaRisposta(out, 200, "OK", mimeTrovato, contenuto);
        } catch (IOException e) {
            inviaRisposta(out, 500, "Internal Server Error", "text/plain; charset=utf-8",
                    "Errore nella lettura del file.");
        }
    }

    private void inviaRisposta(PrintWriter out, int codice, String frase, String tipo, String contenuto) {
        byte[] byteContenuto = contenuto.getBytes(StandardCharsets.UTF_8);
        out.println("ARCH/1.0 " + codice + " " + frase);
        out.println("Content-Type: " + tipo);
        out.println("Content-Length: " + byteContenuto.length);
        out.println();
        out.print(contenuto);
        out.flush();
    }

    private boolean nomeValido(String nome) {
        if (nome.isEmpty()) {
            return false;
        }
        if (nome.contains(".") || nome.contains("/") || nome.contains("\\")) {
            return false;
        }
        return true;
    }
}
