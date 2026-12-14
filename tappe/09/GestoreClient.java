import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;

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
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), false);

        String primaRiga = in.readLine();
        if (primaRiga == null) {
            return;
        }
        System.out.println(primaRiga);

        HashMap<String, String> headers = new HashMap<>();
        boolean fineHeader = false;
        boolean headerErrato = false;

        String riga;
        while ((riga = in.readLine()) != null) {
            System.out.println(riga);
            if (riga.isEmpty()) {
                fineHeader = true;
                break;
            }
            int pos = riga.indexOf(':');
            if (pos <= 0) {
                headerErrato = true;
            } else {
                String chiave = riga.substring(0, pos).trim().toLowerCase();
                String valore = riga.substring(pos + 1).trim();
                headers.put(chiave, valore);
            }
        }

        if (!fineHeader) {
            return;
        }

        if (headerErrato || primaRiga.trim().isEmpty()) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Richiesta non valida.");
            return;
        }

        String[] parti = primaRiga.trim().split("\\s+");
        if (parti.length != 3) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "La richiesta deve avere tre parti.");
            return;
        }

        String comando = parti[0];
        String risorsa = parti[1];
        String versione = parti[2];

        if (!risorsa.startsWith("/") || !versione.startsWith("HTTP/")) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Risorsa o versione non valida.");
            return;
        }

        if (!versione.equals("HTTP/1.0") && !versione.equals("HTTP/1.1")) {
            inviaRisposta(out, 505, "Version Not Supported", "text/plain; charset=utf-8", "Versione non supportata.");
            return;
        }

        if (!comando.equals("GET")) {
            inviaRisposta(out, 501, "Not Implemented", "text/plain; charset=utf-8", "Comando non supportato.");
            return;
        }

        if (!risorsaValida(risorsa)) {
            inviaRisposta(out, 400, "Bad Request", "text/plain; charset=utf-8", "Percorso non ammesso.");
            return;
        }

        File target = new File(dirDocumenti, risorsa.substring(1));
        if (target.isDirectory()) {
            inviaRisposta(out, 404, "Not Found", "text/plain; charset=utf-8", "La risorsa non è un file.");
            return;
        }

        String accept = headers.get("accept");
        File fileTrovato = null;
        String mimeTrovato = null;
        boolean esisteAltroTipo = false;

        if (accept == null || accept.contains("*/*")) {
            for (int i = 0; i < TIPI.length; i++) {
                File f = new File(target.getParentFile(), target.getName() + "." + TIPI[i][0]);
                if (f.isFile()) {
                    fileTrovato = f;
                    mimeTrovato = TIPI[i][1];
                    break;
                }
            }
        } else {
            String[] preferenze = accept.split(",");
            for (int i = 0; i < preferenze.length; i++) {
                String mimeReq = pulisciTipo(preferenze[i]);
                String ext = trovaEstensione(mimeReq);
                if (ext != null) {
                    File f = new File(target.getParentFile(), target.getName() + "." + ext);
                    if (f.isFile()) {
                        fileTrovato = f;
                        mimeTrovato = trovaMime(ext);
                        break;
                    }
                }
            }
            if (fileTrovato == null) {
                for (int i = 0; i < TIPI.length; i++) {
                    File f = new File(target.getParentFile(), target.getName() + "." + TIPI[i][0]);
                    if (f.isFile()) {
                        esisteAltroTipo = true;
                        break;
                    }
                }
            }
        }

        if (fileTrovato == null) {
            if (esisteAltroTipo) {
                inviaRisposta(out, 406, "Not Acceptable", "text/plain; charset=utf-8", "Formato non disponibile.");
            } else {
                inviaRisposta(out, 404, "Not Found", "text/plain; charset=utf-8",
                        "Il file \"" + risorsa + "\" non esiste.");
            }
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
        System.out.println("Stato: " + codice);
        byte[] byteContenuto = contenuto.getBytes(StandardCharsets.UTF_8);
        inviaRiga(out, "HTTP/1.0 " + codice + " " + frase);
        inviaRiga(out, "Content-Type: " + tipo);
        inviaRiga(out, "Content-Length: " + byteContenuto.length);
        inviaRiga(out, "Connection: close");
        inviaRiga(out, "");
        out.print(contenuto);
        out.flush();
    }

    private void inviaRiga(PrintWriter out, String testo) {
        out.print(testo + "\r\n");
    }

    private boolean risorsaValida(String risorsa) {
        if (risorsa.equals("/") || risorsa.endsWith("/") || risorsa.contains("\\")) {
            return false;
        }
        String[] segmenti = risorsa.split("/");
        for (int i = 1; i < segmenti.length; i++) {
            if (segmenti[i].isEmpty() || segmenti[i].contains(".") || segmenti[i].contains("\\")) {
                return false;
            }
        }
        return true;
    }

    private String pulisciTipo(String tipo) {
        int pos = tipo.indexOf(';');
        if (pos != -1) {
            tipo = tipo.substring(0, pos);
        }
        return tipo.trim().toLowerCase();
    }

    private String trovaEstensione(String mime) {
        for (int i = 0; i < TIPI.length; i++) {
            if (pulisciTipo(TIPI[i][1]).equals(mime)) {
                return TIPI[i][0];
            }
        }
        return null;
    }

    private String trovaMime(String estensione) {
        for (int i = 0; i < TIPI.length; i++) {
            if (TIPI[i][0].equalsIgnoreCase(estensione)) {
                return TIPI[i][1];
            }
        }
        return null;
    }
}
