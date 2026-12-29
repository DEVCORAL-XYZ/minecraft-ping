# minecraft-ping

Shows whether a Minecraft Java Edition server is online, with its version, player count and latency. You do not need the game or an account.

Needs Java 17 or newer. No build step or libraries.

```sh
java MinecraftPing.java play.example.com
java MinecraftPing.java 127.0.0.1:25566
java MinecraftPing.java play.example.com --json    # everything the server sent
```

```
Online
Version: Paper 1.21.4
Players: 12 / 100
Latency: 24 ms
```

If you leave out the port, the domain's SRV record is used when it has one, just as the game does. Otherwise the port is 25565.

The exit code is 0 when the server is online, 1 when it cannot be reached and 2 when the address is not valid, so it works in monitoring scripts. IPv6 addresses need a port, such as `::1:25565`. Servers older than 1.7 and Bedrock Edition are not supported.

Run the tests with `javac *.java && java MinecraftPingTest`.
