import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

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
            out.println("ERR SYNTAX");
            out.println();
            return;
        }

        String[] parti = pulita.split("\\s+");
        if (!parti[0].equals("LEGGI")) {
            out.println("ERR UNKNOWNCMD");
            out.println();
            return;
        }

        if (parti.length != 2 || !nomeValido(parti[1])) {
            out.println("ERR SYNTAX");
            out.println();
            return;
        }

        File fileTrovato = null;
        String mimeTrovato = null;
        for (int i = 0; i < TIPI.length; i++) {
            File f = new File(dirDocumenti, parti[1] + "." + TIPI[i][0]);
            if (f.isFile()) {
                fileTrovato = f;
                mimeTrovato = TIPI[i][1];
                break;
            }
        }

        if (fileTrovato == null) {
            out.println("ERR NOTFOUND");
            out.println();
            return;
        }

        boolean statoInviato = false;
        try (BufferedReader lettore = new BufferedReader(
                new InputStreamReader(new FileInputStream(fileTrovato), StandardCharsets.UTF_8))) {
            out.println("OK FILE");
            out.println("Content-Type: " + mimeTrovato);
            out.println();
            statoInviato = true;

            String riga;
            while ((riga = lettore.readLine()) != null) {
                out.println(riga);
            }
        } catch (IOException e) {
            if (!statoInviato) {
                out.println("ERR READ");
                out.println();
            } else {
                System.err.println("Errore lettura durante invio: " + e.getMessage());
            }
        }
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
