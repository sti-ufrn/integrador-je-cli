package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.application.model.OperationException;
import java.io.PrintWriter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.stream.Collectors;
import org.springframework.shell.core.InputReader;
import org.springframework.shell.core.command.Command;
import org.springframework.shell.core.command.CommandContext;
import org.springframework.shell.core.command.CommandExecutor;
import org.springframework.shell.core.command.CommandParser;
import org.springframework.shell.core.command.CommandRegistry;
import org.springframework.shell.core.command.ParsedInput;

final class OneShotRunner {
    private final CommandRegistry registry;
    private final CommandParser parser;
    private final ConsoleIO io;

    OneShotRunner(CommandRegistry registry, CommandParser parser, ConsoleIO io) {
        this.registry = registry;
        this.parser = parser;
        this.io = io;
    }

    void execute(String[] args) {
        try {
            if (args.length == 0 || !HelpText.COMMANDS.contains(args[0])) {
                throw usage();
            }
            ParsedInput input =
                    parser.parse(
                            Arrays.stream(args)
                                    .map(OneShotRunner::quote)
                                    .collect(Collectors.joining(" ")));
            Command command = registry.getCommandByName(input.commandName());
            validate(command, input);
            var context =
                    new CommandContext(
                            input,
                            registry,
                            new PrintWriter(io.out, true, java.nio.charset.StandardCharsets.UTF_8),
                            new InputReader() {});
            var status = new CommandExecutor(registry).execute(context);
            if (status.code() != 0) {
                io.exitCode = status.code();
            }
        } catch (RuntimeException exception) {
            Throwable cause = exception;
            while (cause != null && !(cause instanceof OperationException)) {
                cause = cause.getCause();
            }
            io.fail(cause == null ? usage() : (OperationException) cause);
        }
    }

    private static void validate(Command command, ParsedInput input) {
        validateCommand(command, input);
        var names = new HashSet<String>();
        for (var option : input.options()) {
            String name = option.longName();
            if (name == null || !names.add(name)) {
                throw usage();
            }
            var definition =
                    command.getOptions().stream()
                            .filter(item -> name.equals(item.longName()))
                            .findFirst()
                            .orElseThrow(OneShotRunner::usage);
            validateValue(definition.type(), option.value());
        }
        for (var option : command.getOptions()) {
            if (Boolean.TRUE.equals(option.required()) && !names.contains(option.longName())) {
                throw usage();
            }
        }
    }

    private static void validateCommand(Command command, ParsedInput input) {
        if (command == null || !input.arguments().isEmpty() || !input.subCommands().isEmpty()) {
            throw usage();
        }
    }

    private static void validateValue(Class<?> type, String value) {
        if (type == boolean.class && !"true".equals(value) && !"false".equals(value)) {
            throw usage();
        }
    }

    private static String quote(String value) {
        if (value.contains("\"") || value.chars().anyMatch(Character::isISOControl)) {
            throw usage();
        }
        if (!value.contains(" ")) {
            return value;
        }
        int equals = value.indexOf('=');
        if (value.startsWith("--") && equals > 0) {
            return value.substring(0, equals + 1) + "\"" + value.substring(equals + 1) + "\"";
        }
        return "\"" + value + "\"";
    }

    private static OperationException usage() {
        return new OperationException(
                "USAGE", "Comando, opção ou argumento inválido; consulte help.", 2);
    }
}
