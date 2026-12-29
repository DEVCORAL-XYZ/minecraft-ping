import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Run with: javac *.java && java MinecraftPingTest */
public class MinecraftPingTest {
    private static final String JSON = "{\"players\":{\"max\":20,\"sample\":[{\"name\":\"Alex\"}],\"online\":3},"
            + "\"version\":{\"protocol\":1,\"name\":\"Test 1.0\"}}";

    public static void main(String[] args) throws Exception {
        for (int value : new int[] {0, 127, 128, 25565, Integer.MAX_VALUE, -1}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            MinecraftPing.writeVarInt(new DataOutputStream(bytes), value);
            DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
            check(MinecraftPing.readVarInt(input) == value, "VarInt " + value);
        }

        check(MinecraftPing.parseAddress("play.test:123").port() == 123, "port");
        for (String bad : new String[] {"host:abc", "host:70000", ":25565"}) {
            try {
                MinecraftPing.parseAddress(bad);
            } catch (IllegalArgumentException expected) {
                continue;
            }
            check(false, "accepted " + bad);
        }

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread fakeServer = new Thread(() -> answerOnePing(server));
            fakeServer.start();
            String result = MinecraftPing.describe(
                    MinecraftPing.ping(new MinecraftPing.Address("127.0.0.1", server.getLocalPort())));
            check(result.contains("Version: Test 1.0"), result);
            check(result.contains("Players: 3 / 20"), result);
            fakeServer.join();
        }
        System.out.println("All tests passed");
    }

    private static void answerOnePing(ServerSocket server) {
        try (Socket client = server.accept()) {
            DataInputStream input = new DataInputStream(client.getInputStream());
            for (int packet = 0; packet < 2; packet++) {
                input.readFully(new byte[MinecraftPing.readVarInt(input)]);
            }

            byte[] json = JSON.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            DataOutputStream packet = new DataOutputStream(body);
            MinecraftPing.writeVarInt(packet, 0);
            MinecraftPing.writeVarInt(packet, json.length);
            packet.write(json);

            DataOutputStream output = new DataOutputStream(client.getOutputStream());
            MinecraftPing.writeVarInt(output, body.size());
            output.write(body.toByteArray());
        } catch (Exception error) {
            error.printStackTrace();
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}
