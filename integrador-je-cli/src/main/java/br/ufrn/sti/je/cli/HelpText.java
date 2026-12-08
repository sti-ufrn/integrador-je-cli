package br.ufrn.sti.je.cli;

import br.ufrn.sti.je.cli.config.BuildInfo;
import java.io.PrintStream;
import java.util.Set;

final class HelpText {
    private static final String VERSION_LINE = BuildInfo.get("title") + " " + BuildInfo.VERSION;
    private static final String HEADER =
            VERSION_LINE
                    + "\n"
                    + BuildInfo.get("institution")
                    + " (UFRN)\nSuperintendência de Tecnologia da Informação (STI)";
    static final Set<String> COMMANDS =
            Set.of("run", "validate", "resume", "report", "resolve", "close");
    static final String TEXT =
            """
            Uso: integrador-je <comando> [opções]

            Uso diário
              run --dry-run       Validar sem enviar. Corrija a origem e repita se houver erros.
              run                 Reler a origem, validar e enviar ao JE somente com autorização.

            Diagnóstico e consulta
              --test-conn         Testar JDBC, Swagger, login no JE e estrutura dos dois SQLs.
              validate            Conferir configuração e arquivos SQL.
              report              Consultar o relatório local com --run-id <uuid>.

            Recuperação
              O relatório indica o comando e preenche os IDs quando há uma pendência.
              resume              Retomar um envio interrompido ou reler pendências incrementais.
              help advanced       Consultar as opções avançadas de recuperação.

            Ajuda e opções
              <comando> --help    Ver a sintaxe e as opções do comando.
              help | --help       Exibir esta ajuda.
              --about             Ver descrição, repositório e contato institucional.
              --version | version Ver a versão sem testar conexões.
              --skip-conn-check   Pular o diagnóstico automático.

            O --test-conn tenta o login uma vez. Em caso de recusa, confira o acesso antes de repetir.
            Variáveis do ambiente prevalecem sobre o .env. Consulte o README para configurar.
            Saída: 0 sucesso, 2 uso/configuração, 3 rejeição/pendência, 4 falha operacional, 5 incerto.
            """;

    private HelpText() {}

    private static void header(PrintStream out) {
        out.println(HEADER);
        out.println();
    }

    static boolean printIfRequested(String[] args, PrintStream out) {
        if (java.util.Arrays.equals(args, new String[] {"help", "advanced"})) {
            header(out);
            out.println("Recuperação avançada");
            out.print(commandHelpText("resolve"));
            out.print(commandHelpText("close"));
            return true;
        }
        if (commandHelp(args)) {
            String command = args[0].equals("help") ? args[1] : args[0];
            header(out);
            out.print(commandHelpText(command));
            return true;
        }
        if (args.length > 1) {
            return false;
        }
        String option = args.length == 0 ? "--help" : args[0];
        if (Set.of("help", "--help", "-h").contains(option)) {
            header(out);
            out.print(TEXT);
            return true;
        }
        if (Set.of("--version", "version").contains(option)) {
            out.println(VERSION_LINE);
            return true;
        }
        if ("--about".equals(option)) {
            header(out);
            out.println(BuildInfo.get("description"));
            out.println();
            out.println("Projeto  " + BuildInfo.get("repository"));
            out.println("Contato  " + BuildInfo.get("contact"));
            return true;
        }
        return false;
    }

    private static String commandHelpText(String command) {
        String details =
                switch (command) {
                    case "run" ->
                            """
                            Uso: integrador-je run [--dry-run] [--verbose] [--format text|markdown|json]
                            Comece com run --dry-run. Corrija as ocorrências na origem e repita a validação.
                            Com autorização, run relê os dados e envia estudantes antes das matrículas.
                            Na carga completa em homologação do MEC, os inválidos ficam em pending.csv.
                            Uma nova carga pode reenviar dados e preserva as anteriores em aberto.
                            --dry-run prepara e valida sem autenticar ou enviar ao JE.
                            --verbose mostra progresso sanitizado em stderr.
                            --format seleciona o relatório apresentado em stdout.
                            """;
                    case "validate" ->
                            """
                            Uso: integrador-je validate [--connect-source] [--authenticate] [--verbose]
                            Valida configuração e consultas. A conexão e a autenticação são opcionais.
                            --connect-source verifica a origem configurada.
                            --authenticate verifica a autenticação no JE.
                            --verbose mostra progresso sanitizado em stderr.
                            """;
                    case "resume" ->
                            """
                            Uso: integrador-je resume --run-id <uuid> [--verbose] [--format text|markdown|json]
                            Na carga completa, envia os lotes pendentes já preparados, sem reler a origem.
                            No modo incremental, relê as pendências da execução mais recente.
                            Na homologação do MEC, com todos os estudantes aceitos, lotes incertos
                            permitem seguir só com matrículas nunca tentadas, com pausa entre envios.
                            Para repetir um lote incerto na mesma execução, concilie-o antes.
                            """;
                    case "report" ->
                            """
                            Uso: integrador-je report --run-id <uuid> [--format text|markdown|json]
                            Apresenta o relatório da execução sem acessar a origem ou o JE.
                            """;
                    case "resolve" ->
                            """
                            Uso: integrador-je resolve --run-id <uuid> --batch-id <id>
                                 --decision accepted|not-applied --operator <referência> --evidence <referência>
                            Opção avançada. Registra a conferência externa de um lote incerto, sem enviar dados.
                            accepted confirma o recebimento. not-applied permite nova tentativa explícita.
                            Não informe dados pessoais ou credenciais nas referências.
                            """;
                    case "close" ->
                            """
                            Uso: integrador-je close --run-id <uuid> --reason <motivo>
                            Opção avançada. Encerra a execução após a reconciliação de resultados incertos.
                            Preserva o histórico e impede a retomada de uma carga desatualizada.
                            Pendências incrementais permanecem para o próximo run.
                            Não informe dados pessoais ou credenciais no motivo.
                            """;
                    default -> throw new IllegalArgumentException();
                };
        if (Set.of("run", "resume").contains(command)) {
            details +=
                    """
                    --parallelism N limita os lotes simultâneos (1 a 100, padrão 1).
                    --batch-interval 1s ou 250ms define a espera global (0s a 86400s).
                    Padrão de 1s na homologação oficial do MEC e 0s nos demais destinos.
                    Em série, a espera começa após a resposta. Em paralelo, espaça os inícios.
                    Estudantes terminam antes das matrículas. HTTP 429 pausa novos envios.
                    """;
        }
        return details + "\nUse integrador-je --help para a lista completa de comandos.\n";
    }

    private static boolean commandHelp(String[] args) {
        return args.length == 2
                && ((COMMANDS.contains(args[0]) && Set.of("--help", "-h").contains(args[1]))
                        || (args[0].equals("help") && COMMANDS.contains(args[1])));
    }
}
