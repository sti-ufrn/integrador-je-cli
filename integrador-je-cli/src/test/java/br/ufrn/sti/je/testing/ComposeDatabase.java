package br.ufrn.sti.je.testing;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

/** Banco de integração isolado por projeto Docker Compose. */
public final class ComposeDatabase {
    private final String service;
    private final String project = "je-it-" + UUID.randomUUID().toString().replace("-", "");
    private int port;

    public ComposeDatabase(String service) {
        this.service = service;
    }

    public void start() {
        port = Integer.parseInt(execute("start"));
    }

    public void startWithFixture() {
        port = Integer.parseInt(execute("start-fixture"));
    }

    public void stop() {
        execute("stop");
    }

    public String getHost() {
        return "127.0.0.1";
    }

    public int getMappedPort(int ignored) {
        return port;
    }

    public String getJdbcUrl() {
        String options =
                service.equals("mariadb")
                        ? "sslMode=disable"
                        : "ApplicationName=integrador-je-test";
        return "jdbc:" + service + "://127.0.0.1:" + port + "/fixture?" + options;
    }

    public String getUsername() {
        return "fixture";
    }

    public String getPassword() {
        return "fixture";
    }

    private String execute(String action) {
        Path script =
                Path.of(System.getProperty("project.root"), "scripts/test/support/compose-db.sh");
        try {
            Process process =
                    new ProcessBuilder(script.toString(), action, project, service)
                            .redirectError(ProcessBuilder.Redirect.INHERIT)
                            .start();
            String output =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                            .trim();
            if (process.waitFor() != 0) {
                throw new IllegalStateException(
                        "Falha no Docker Compose de integração: " + service);
            }
            return output;
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Falha ao executar Docker Compose", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Execução Docker Compose interrompida", ex);
        }
    }
}
