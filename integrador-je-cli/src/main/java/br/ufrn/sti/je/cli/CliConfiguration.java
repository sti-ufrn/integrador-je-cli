package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.cli.config.AppProperties;
import br.ufrn.sti.je.cli.config.ComponentFactory;
import br.ufrn.sti.je.cli.config.CredentialValues;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.shell.core.command.CommandParser;
import org.springframework.shell.core.command.CommandRegistry;

/** Configuração Spring do processo CLI, sem servidor web ou sessão interativa. */
@SpringBootApplication(scanBasePackages = "br.ufrn.sti.je.cli")
@EnableConfigurationProperties(AppProperties.class)
public class CliConfiguration {
    @Bean
    CredentialValues credentialValues(ConfigurableEnvironment environment) {
        return new CredentialValues(environment);
    }

    @Bean(name = "springShellApplicationRunner")
    ApplicationRunner runner(
            CommandRegistry registry,
            CommandParser parser,
            ConsoleIO io,
            ComponentFactory factory) {
        return args -> {
            String[] command = args.getSourceArgs();
            if (command.length == 1 && "--test-conn".equals(command[0])) {
                io.exitCode = factory.diagnose(io.err);
            } else {
                new OneShotRunner(registry, parser, io).execute(command);
            }
        };
    }
}
