import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;

/** Shows whether a Minecraft Java Edition server is online, and who is on it. */
public class MinecraftPing {
    private static final int DEFAULT_PORT = 25565;
    private static final int TIMEOUT_MS = 5000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    record Address(String host, int port) {}

    record Status(String json, long latencyMs) {}

    public static void main(String[] args) {
        boolean rawJson = args.length == 2 && args[1].equals("--json");
        if (args.length != 1 && !rawJson) {
            System.err.println("Usage: java MinecraftPing.java HOST[:PORT] [--json]");
            System.exit(2);
        }

        try {
            Status status = ping(parseAddress(args[0]));
            System.out.println(rawJson ? status.json() : describe(status));
        } catch (IllegalArgumentException error) {
            System.err.println(error.getMessage());
            System.exit(2);
        } catch (IOException error) {
            System.err.println("Offline or unreachable: " + error.getMessage());
            System.exit(1);
        }
    }

    /** Reads "host" or "host:port". Without a port, the DNS SRV record is tried first, as the game does. */
    static Address parseAddress(String text) {
        int colon = text.lastIndexOf(':');
        if (colon < 0) {
            return lookUpSrvRecord(text);
        }
        try {
            int port = Integer.parseInt(text.substring(colon + 1));
            if (colon > 0 && port >= 1 && port <= 65535) {
                return new Address(text.substring(0, colon), port);
            }
        } catch (NumberFormatException ignored) {
            // Reported below.
        }
        throw new IllegalArgumentException("Not a valid address: " + text);
    }

    private static Address lookUpSrvRecord(String host) {
        try {
            Attribute records = new InitialDirContext()
                    .getAttributes("dns:/_minecraft._tcp." + host, new String[] {"SRV"})
                    .get("SRV");
            if (records != null) {
                // The record holds: priority, weight, port, target.
                String[] fields = records.get().toString().split(" ");
                return new Address(fields[3].replaceAll("\\.$", ""), Integer.parseInt(fields[2]));
            }
        } catch (NamingException ignored) {
            // Most servers have no SRV record, so use the default port.
        }
        return new Address(host, DEFAULT_PORT);
    }

    /** Asks the server for its status, using the protocol's Server List Ping. */
    static Status ping(Address address) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setSoTimeout(TIMEOUT_MS);
            socket.connect(new InetSocketAddress(address.host(), address.port()), TIMEOUT_MS);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            DataInputStream input = new DataInputStream(socket.getInputStream());

            ByteArrayOutputStream handshakeBytes = new ByteArrayOutputStream();
            DataOutputStream handshake = new DataOutputStream(handshakeBytes);
            byte[] host = address.host().getBytes(StandardCharsets.UTF_8);
            writeVarInt(handshake, 0); // Packet id: handshake
            writeVarInt(handshake, -1); // Protocol version: -1 means "only asking for status"
            writeVarInt(handshake, host.length);
            handshake.write(host);
            handshake.writeShort(address.port());
            writeVarInt(handshake, 1); // Next state: status

            writePacket(output, handshakeBytes.toByteArray());
            writePacket(output, new byte[] {0}); // Packet id: status request

            long start = System.nanoTime();
            output.flush();
            readVarInt(input); // Packet length, not needed
            long latencyMs = (System.nanoTime() - start) / 1_000_000;

            int packetId = readVarInt(input);
            int length = readVarInt(input);
            if (packetId != 0 || length < 0 || length > MAX_RESPONSE_BYTES) {
                throw new IOException("this does not look like a Minecraft server");
            }
            byte[] json = new byte[length];
            input.readFully(json);
            return new Status(new String(json, StandardCharsets.UTF_8), latencyMs);
        }
    }

    static String describe(Status status) {
        String version = find(status.json(), "\"version\"\\s*:\\s*\\{[^}]*?\"name\"\\s*:\\s*\"([^\"]*)\"");
        String online = find(status.json(), "\"online\"\\s*:\\s*(\\d+)");
        String max = find(status.json(), "\"max\"\\s*:\\s*(-?\\d+)");
        return "Online\nVersion: %s\nPlayers: %s / %s\nLatency: %d ms"
                .formatted(version, online, max, status.latencyMs());
    }

    private static String find(String text, String pattern) {
        Matcher matcher = Pattern.compile(pattern).matcher(text);
        return matcher.find() ? matcher.group(1) : "unknown";
    }

    private static void writePacket(DataOutputStream output, byte[] packet) throws IOException {
        writeVarInt(output, packet.length);
        output.write(packet);
    }

    /** VarInts hold 7 bits per byte. The top bit says that another byte follows. */
    static void writeVarInt(DataOutputStream output, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            output.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        output.writeByte(value);
    }

    static int readVarInt(DataInputStream input) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int current = input.readUnsignedByte();
            value |= (current & 0x7F) << shift;
            if ((current & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("this does not look like a Minecraft server");
    }
}
