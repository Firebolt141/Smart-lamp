import com.lampbridge.LampState;
import com.lampbridge.Sinric;
import com.lampbridge.WsClient;
import java.util.Map;

/** Connects to the local mock server and prints what the lamp was told to do. */
public class BridgeTest {
    public static void main(String[] args) throws Exception {
        LampState lamp = new LampState((command, cool, warm) ->
                System.out.println("lamp " + command + " cool " + cool + " warm " + warm));
        Sinric sinric = new Sinric("test-secret", "dev1", "ring1", lamp);
        try (WsClient socket = new WsClient(args[0], Map.of("appkey", "test-key"), 5000)) {
            socket.ping();
            while (true) {
                String message = socket.receive();
                if (message.equals("done")) return;
                String reply = sinric.handle(message);
                socket.send(reply == null ? "ignored" : reply);
            }
        }
    }
}
