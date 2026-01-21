/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Main.java to edit this template
 */
package rs.ao2026_server;

import java.io.*;
import java.net.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import rs.ao2026.shared.Korisnik;
import rs.ao2026.shared.Prijava;

public class Server {
    private static final int PORT = 1234;
    private static List<Korisnik> korisnici = Collections.synchronizedList(new ArrayList<>());
    private static List<Prijava> prijave = Collections.synchronizedList(new ArrayList<>());
    private static final String DATA_FILE = "podaci.dat";

    public static void main(String[] args) {
        ucitajPodatke();
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("AO 2026 Server pokrenut...");
            while (true) {
                Socket client = serverSocket.accept();
                new Thread(new ClientHandler(client)).start();
            }
        } catch (IOException e) { e.printStackTrace(); }
    }

    // Handler za klijente
    static class ClientHandler implements Runnable {
        private Socket socket;
        private ObjectOutputStream out;
        private ObjectInputStream in;
        private Korisnik ulogovaniKorisnik = null;

        public ClientHandler(Socket socket) { this.socket = socket; }

        @Override
        public void run() {
            try {
                out = new ObjectOutputStream(socket.getOutputStream());
                in = new ObjectInputStream(socket.getInputStream());
                out.writeObject("Uspešno povezivanje na AO 2026 Server!");

                while (true) {
                    String komanda = (String) in.readObject();
                    switch (komanda) {
                        case "REGISTRACIJA": registrujKorisnika(); break;
                        case "LOGIN": loginKorisnika(); break;
                        case "NOVA_PRIJAVA": dodajPrijavu(); break;
                        case "PREGLED": posaljiPrijave(); break;
                        case "IZMENA": izmeniPrijavu(); break;
                        case "EXIT": return;
                    }
                }
            } catch (Exception e) {
                System.out.println("Klijent diskonektovan.");
            }
        }

        private void registrujKorisnika() throws Exception {
            Korisnik k = (Korisnik) in.readObject();
            synchronized (korisnici) {
                for (Korisnik postojeci : korisnici) {
                    if (postojeci.getUsername().equals(k.getUsername())) {
                        out.writeObject("ERR: Username zauzet!"); return;
                    }
                }
                korisnici.add(k);
                sacuvajPodatke();
                out.writeObject("OK: Registracija uspela!");
            }
        }

        private void loginKorisnika() throws Exception {
            String user = (String) in.readObject();
            String pass = (String) in.readObject();
            Korisnik nadjen = null;
            for (Korisnik k : korisnici) {
                if (k.getUsername().equals(user) && k.getPassword().equals(pass)) {
                    nadjen = k;
                    break;
                }
            }
            if (nadjen != null) {
                ulogovaniKorisnik = nadjen;
                out.writeObject("OK");
                out.writeObject(nadjen); // Pošalji podatke o korisniku klijentu
            } else {
                out.writeObject("ERR: Pogrešni podaci!");
            }
            out.flush();
        }

        private void dodajPrijavu() throws Exception {
            Prijava p = (Prijava) in.readObject();
            String validation = proveriOgranicenja(p);
            if (!validation.equals("OK")) {
                out.writeObject(validation);
            } else {
                prijave.add(p);
                sacuvajPodatke();
                generisiTekstualniFajl(p);
                out.writeObject("OK: Prijava uspešna! Generisan fajl.");
            }
        }

        private String proveriOgranicenja(Prijava p) {
            long vecernje = prijave.stream().filter(pr -> pr.getJmbg().equals(p.getJmbg()) && pr.getSmena().equals("vecernja")).count();
            long popodnevne = prijave.stream().filter(pr -> pr.getJmbg().equals(p.getJmbg()) && pr.getSmena().equals("popodnevna")).count();
            
            if (p.getSmena().equals("vecernja") && vecernje >= 3) return "ERR: Max 3 večernje smene!";
            if (p.getSmena().equals("popodnevna") && popodnevne >= 5) return "ERR: Max 5 popodnevnih smena!";
            
            boolean vecPrijavljen = prijave.stream().anyMatch(pr -> pr.getJmbg().equals(p.getJmbg()) && pr.getDatumVolontiranja().equals(p.getDatumVolontiranja()));
            if (vecPrijavljen) return "ERR: Već imate prijavu za taj dan!";

            Set<String> pozicije = new HashSet<>();
            prijave.stream().filter(pr -> pr.getJmbg().equals(p.getJmbg())).forEach(pr -> pozicije.add(pr.getPozicija()));
            if (pozicije.size() >= 2 && !pozicije.contains(p.getPozicija())) return "ERR: Možete birati samo prve dve izabrane pozicije!";

            return "OK";
        }

        private void posaljiPrijave() throws Exception {
            String jmbg = (String) in.readObject();
            List<Prijava> filtrirane = new ArrayList<>();
            for (Prijava p : prijave) if (p.getJmbg().equals(jmbg)) filtrirane.add(p);
            out.writeObject(filtrirane);
        }

        private void izmeniPrijavu() throws Exception {
            int index = (int) in.readObject();
            Prijava nova = (Prijava) in.readObject();
            String jmbg = (String) in.readObject();
            
            List<Prijava> korisnikove = new ArrayList<>();
            for(Prijava p : prijave) if(p.getJmbg().equals(jmbg)) korisnikove.add(p);

            Prijava stara = korisnikove.get(index);
            if (stara.getStatus().equals("ZAKLJUČANA") || stara.getStatus().equals("ZAVRŠENA")) {
                out.writeObject("ERR: Prijava je zaključana (manje od 24h do smene)!");
            } else {
                prijave.remove(stara);
                prijave.add(nova);
                sacuvajPodatke();
                out.writeObject("OK: Izmena sačuvana!");
            }
        }

        private void generisiTekstualniFajl(Prijava p) {
            try (PrintWriter writer = new PrintWriter("potvrda_" + p.getJmbg() + ".txt")) {
                writer.println("POTVRDA O PRIJAVI ZA AO 2026");
                writer.println("Ime: " + p.getIme());
                writer.println("JMBG: " + p.getJmbg());
                writer.println("Datum: " + p.getDatumVolontiranja());
                writer.println("Smena: " + p.getSmena());
                writer.println("Pozicija: " + p.getPozicija());
            } catch (Exception e) { e.printStackTrace(); }
        }
    }

    private static void sacuvajPodatke() {
        try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(DATA_FILE))) {
            oos.writeObject(new ArrayList<>(korisnici));
            oos.writeObject(new ArrayList<>(prijave));
        } catch (IOException e) { e.printStackTrace(); }
    }

    private static void ucitajPodatke() {
        File f = new File(DATA_FILE);
        if (!f.exists()) return;
        try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(f))) {
            korisnici = Collections.synchronizedList((List<Korisnik>) ois.readObject());
            prijave = Collections.synchronizedList((List<Prijava>) ois.readObject());
        } catch (Exception e) { System.out.println("Nema prethodnih podataka."); }
    }
}
