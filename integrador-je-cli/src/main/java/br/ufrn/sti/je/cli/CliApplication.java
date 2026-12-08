package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.core.env.MapPropertySource;

/** Inicializa o CLI e retorna ao sistema operacional o código da operação solicitada. */
public final class CliApplication {
    private CliApplication() {}

    /**
     * Inicia o processo e encaminha os argumentos ao CLI.
     *
     * @param args comando e opções recebidos pelo processo
     */
    public static void main(String[] args) {
        System.exit(execute(args, System.out, System.err, System.getenv(), Path.of(".env")));
    }

    /**
     * Executa um comando com fluxos e configuração fornecidos pelo chamador.
     *
     * @param args comando e opções
     * @param out saída dos resultados
     * @param err saída de falhas e progresso
     * @param environment variáveis que prevalecem sobre o arquivo local
     * @param envFile caminho do arquivo local de configuração
     * @return código de saída do comando
     */
    public static int execute(
            String[] args,
            PrintStream out,
            PrintStream err,
            Map<String, String> environment,
            Path envFile) {
        var arguments = new ArrayList<>(Arrays.asList(args));
        boolean skip = arguments.remove("--skip-conn-check");
        if (skip
                && (arguments.contains("--test-conn") || arguments.contains("--skip-conn-check"))) {
            err.println("Opções de conexão incompatíveis ou repetidas.");
            return 2;
        }
        String[] command = arguments.toArray(String[]::new);
        if (HelpText.printIfRequested(command, out)) {
            return 0;
        }
        ConsoleIO io = new ConsoleIO(out, err, skip);
        try {
            Map<String, Object> properties = EnvFile.load(envFile, environment);
            SpringApplication app = new SpringApplication(CliConfiguration.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setBannerMode(Banner.Mode.OFF);
            app.setLogStartupInfo(false);
            app.setAddCommandLineProperties(false);
            app.addInitializers(
                    context -> {
                        context.getEnvironment()
                                .getPropertySources()
                                .addFirst(
                                        new MapPropertySource("local-cli-environment", properties));
                        context.getBeanFactory().registerSingleton("consoleIO", io);
                    });
            try (var _ = app.run(command)) {
                return io.exitCode;
            }
        } catch (OperationException exception) {
            io.fail(exception);
        } catch (RuntimeException exception) {
            io.fail(
                    new OperationException(
                            "CONFIG_START",
                            "Não foi possível iniciar o CLI; revise a configuração.",
                            2));
        }
        return io.exitCode;
    }
}
