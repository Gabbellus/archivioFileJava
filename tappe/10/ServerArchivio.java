import java.io.*;
import java.net.*;

public class ServerArchivio {

    private static final int PORTA = 3000;

    public static void main(String[] args) {
        File dirDocumenti = new File("documenti");
        if (!dirDocumenti.exists()) {
            dirDocumenti.mkdir();
        }

        System.out.println("Server avviato sulla porta " + PORTA);

        try (ServerSocket serverSocket = new ServerSocket(PORTA)) {
            while (true) {
                try {
                    Socket socket = serverSocket.accept();
                    GestoreClient gestore = new GestoreClient(socket, dirDocumenti);
                    gestore.start();
                } catch (IOException e) {
                    System.err.println("Errore connessione: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Errore avvio server: " + e.getMessage());
        }
    }
}
