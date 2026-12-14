import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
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
            inviaErrore(out, 400, "Bad Request", "Richiesta non valida.");
            return;
        }

        String[] parti = primaRiga.trim().split("\\s+");
        if (parti.length != 3) {
            inviaErrore(out, 400, "Bad Request", "La richiesta deve avere tre parti.");
            return;
        }

        String comando = parti[0];
        String risorsa = parti[1];
        String versione = parti[2];

        if (!risorsa.startsWith("/") || !versione.startsWith("HTTP/")) {
            inviaErrore(out, 400, "Bad Request", "Risorsa o versione non valida.");
            return;
        }

        if (!versione.equals("HTTP/1.0") && !versione.equals("HTTP/1.1")) {
            inviaErrore(out, 505, "Version Not Supported", "Versione non supportata.");
            return;
        }

        if (!risorsaValida(risorsa)) {
            inviaErrore(out, 400, "Bad Request", "Percorso non ammesso.");
            return;
        }

        switch (comando) {
            case "GET":
                gestisciLettura(out, risorsa, headers, false);
                break;
            case "HEAD":
                gestisciLettura(out, risorsa, headers, true);
                break;
            case "PUT":
                gestisciScrittura(in, out, risorsa, headers);
                break;
            default:
                inviaErrore(out, 501, "Not Implemented", "Comando non supportato.");
                break;
        }
    }

    private void gestisciLettura(PrintWriter out, String risorsa,
                                 HashMap<String, String> headers, boolean soloHead) {
        File target = new File(dirDocumenti, risorsa.substring(1));
        if (target.isDirectory()) {
            inviaErrore(out, 404, "Not Found", "La risorsa non è un file.");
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
                inviaErrore(out, 406, "Not Acceptable", "Formato non disponibile.");
            } else {
                inviaErrore(out, 404, "Not Found", "Il file \"" + risorsa + "\" non esiste.");
            }
            return;
        }

        DateTimeFormatter formatoData = DateTimeFormatter.RFC_1123_DATE_TIME;
        long modMillis = fileTrovato.lastModified();
        String lastModified = formatoData.format(Instant.ofEpochMilli(modMillis).atZone(ZoneOffset.UTC));

        if (headers.containsKey("if-modified-since")) {
            try {
                Instant dataClient = ZonedDateTime.parse(headers.get("if-modified-since"), formatoData).toInstant();
                if (modMillis / 1000 <= dataClient.getEpochSecond()) {
                    inviaRisposta(out, 304, "Not Modified", null, 0, lastModified, "", true);
                    return;
                }
            } catch (DateTimeParseException e) {
            }
        }

        try {
            byte[] dati = Files.readAllBytes(fileTrovato.toPath());
            String contenuto = new String(dati, StandardCharsets.UTF_8);
            inviaRisposta(out, 200, "OK", mimeTrovato, dati.length, lastModified, contenuto, soloHead);
        } catch (IOException e) {
            inviaErrore(out, 500, "Internal Server Error", "Errore nella lettura del file.");
        }
    }

    private void gestisciScrittura(BufferedReader in, PrintWriter out,
                                   String risorsa, HashMap<String, String> headers) throws IOException {
        if (!headers.containsKey("content-length")) {
            inviaErrore(out, 411, "Length Required", "Content-Length mancante.");
            return;
        }

        int lunghezza;
        try {
            lunghezza = Integer.parseInt(headers.get("content-length"));
            if (lunghezza < 0) {
                inviaErrore(out, 400, "Bad Request", "Content-Length negativo.");
                return;
            }
        } catch (NumberFormatException e) {
            inviaErrore(out, 400, "Bad Request", "Content-Length non valido.");
            return;
        }

        if (!headers.containsKey("content-type")) {
            inviaErrore(out, 400, "Bad Request", "Content-Type mancante.");
            return;
        }

        String tipo = pulisciTipo(headers.get("content-type"));
        String ext = trovaEstensione(tipo);
        if (ext == null) {
            inviaErrore(out, 415, "Unsupported Media Type", "Tipo non supportato.");
            return;
        }

        StringBuilder corpo = new StringBuilder();
        int byteLetti = 0;
        while (byteLetti < lunghezza) {
            int c = in.read();
            if (c == -1) {
                break;
            }
            corpo.append((char) c);
            byteLetti += String.valueOf((char) c).getBytes(StandardCharsets.UTF_8).length;
        }

        if (byteLetti < lunghezza) {
            inviaErrore(out, 400, "Bad Request", "Contenuto incompleto.");
            return;
        }

        File fileBase = new File(dirDocumenti, risorsa.substring(1));
        File cartella = fileBase.getParentFile();
        if (cartella == null || !cartella.isDirectory()) {
            inviaErrore(out, 404, "Not Found", "Cartella inesistente.");
            return;
        }

        File fileFinale = new File(cartella, fileBase.getName() + "." + ext);
        boolean esisteva = fileFinale.exists();

        try {
            byte[] daScrivere = corpo.toString().getBytes(StandardCharsets.UTF_8);
            Files.write(fileFinale.toPath(), daScrivere);
            if (esisteva) {
                inviaRisposta(out, 200, "OK", "text/plain; charset=utf-8", 16, null, "File aggiornato.\n", false);
            } else {
                inviaRisposta(out, 201, "Created", "text/plain; charset=utf-8", 13, null, "File creato.\n", false);
            }
        } catch (IOException e) {
            inviaErrore(out, 500, "Internal Server Error", "Errore scrittura file.");
        }
    }

    private void inviaRisposta(PrintWriter out, int codice, String frase, String tipo,
                               int lunghezza, String lastModified, String contenuto, boolean soloHead) {
        System.out.println("Stato: " + codice);
        inviaRiga(out, "HTTP/1.0 " + codice + " " + frase);
        if (codice != 304) {
            inviaRiga(out, "Content-Type: " + tipo);
            inviaRiga(out, "Content-Length: " + lunghezza);
        }
        if (lastModified != null) {
            inviaRiga(out, "Last-Modified: " + lastModified);
        }
        inviaRiga(out, "Connection: close");
        inviaRiga(out, "");
        if (!soloHead) {
            out.print(contenuto);
        }
        out.flush();
    }

    private void inviaErrore(PrintWriter out, int codice, String frase, String msg) {
        byte[] dati = (msg + "\n").getBytes(StandardCharsets.UTF_8);
        inviaRisposta(out, codice, frase, "text/plain; charset=utf-8", dati.length, null, msg + "\n", false);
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
