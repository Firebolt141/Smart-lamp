import com.lampbridge.Lamp;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Reads lines "format cmd cold warm tx seed expectedHex" and checks the encoder. */
public class LampTest {
    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        int ok = 0, total = 0;
        for (String line; (line = in.readLine()) != null; ) {
            String[] f = line.trim().split(" ");
            int cmd = Integer.parseInt(f[1]), cold = Integer.parseInt(f[2]),
                warm = Integer.parseInt(f[3]), tx = Integer.parseInt(f[4]),
                seed = Integer.parseInt(f[5]);
            Lamp.configure(f[8], Integer.parseInt(f[7]));
            byte[] packet = f[0].equals("v3")
                ? Lamp.v3(cmd, cold, warm, tx, seed)
                : Lamp.v1a(cmd, cold, warm, tx, seed);
            StringBuilder hex = new StringBuilder();
            for (byte b : packet) hex.append(String.format("%02x", b));
            total++;
            if (hex.toString().equals(f[6])) ok++;
            else System.out.println("MISMATCH " + line + " got " + hex);
        }
        System.out.println(ok + "/" + total + " captured packets reproduced exactly");
        if (ok != total || total == 0) System.exit(1);
    }
}
