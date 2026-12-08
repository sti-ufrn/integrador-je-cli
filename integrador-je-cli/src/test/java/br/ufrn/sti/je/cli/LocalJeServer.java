package br.ufrn.sti.je.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

record LocalJeServer(
        HttpsServer server, SSLContext previous, List<String> paths, List<String> bodies)
        implements AutoCloseable {
    static LocalJeServer start(Path directory) throws Exception {
        SSLContext previous = SSLContext.getDefault();
        SSLContext tls = localTls(directory);
        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls));
        List<String> paths = new CopyOnWriteArrayList<>();
        server.createContext(
                "/api/recebimento/swagger-ui/index.html",
                exchange -> {
                    paths.add(exchange.getRequestURI().getPath());
                    exchange.sendResponseHeaders(200, -1);
                    exchange.close();
                });
        List<String> bodies = new CopyOnWriteArrayList<>();
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    paths.add(path);
                    bodies.add(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    String payload =
                            Base64.getUrlEncoder()
                                    .withoutPadding()
                                    .encodeToString(
                                            ("{\"exp\":"
                                                            + Instant.now()
                                                                    .plusSeconds(3600)
                                                                    .getEpochSecond()
                                                            + "}")
                                                    .getBytes(StandardCharsets.UTF_8));
                    byte[] response =
                            (path.endsWith("/auth/login")
                                            ? "{\"accessToken\":\"e30." + payload + ".synthetic\"}"
                                            : "{}")
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    exchange.close();
                });
        server.setExecutor(task -> Thread.startVirtualThread(task));
        server.start();
        SSLContext.setDefault(tls);
        return new LocalJeServer(server, previous, paths, bodies);
    }

    String target() {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        SSLContext.setDefault(previous);
    }

    private static SSLContext localTls(Path directory) throws Exception {
        Path keys = directory.resolve("fixture.p12");
        Process process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                "fixture",
                                "-keyalg",
                                "RSA",
                                "-keysize",
                                "2048",
                                "-validity",
                                "2",
                                "-storetype",
                                "PKCS12",
                                "-keystore",
                                keys.toString(),
                                "-storepass",
                                "changeit",
                                "-dname",
                                "CN=localhost",
                                "-ext",
                                "SAN=IP:127.0.0.1,DNS:localhost")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
        assertThat(process.waitFor()).isZero();
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(keys)) {
            store.load(input, "changeit".toCharArray());
        }
        var keysFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keysFactory.init(store, "changeit".toCharArray());
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(store);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(keysFactory.getKeyManagers(), trust.getTrustManagers(), null);
        return tls;
    }
}
