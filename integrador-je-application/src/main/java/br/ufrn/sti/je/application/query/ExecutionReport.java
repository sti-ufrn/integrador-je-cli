package br.ufrn.sti.je.application.query;

import br.ufrn.sti.je.application.model.BatchDescriptor;
import br.ufrn.sti.je.application.model.BatchState;
import br.ufrn.sti.je.application.model.Notice;
import br.ufrn.sti.je.application.model.RunIdentity;
import br.ufrn.sti.je.application.model.RunManifest;
import br.ufrn.sti.je.application.model.ValidationSummary;
import br.ufrn.sti.je.domain.model.Endpoint;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Visão de uma execução para apresentação ao operador, sem os registros dos lotes.
 *
 * @param formatVersion versão do formato do relatório
 * @param runId identificador da execução
 * @param cliVersion versão do CLI usada na execução
 * @param identity instituição, ambiente, destino e contrato
 * @param mode indicação de envio ou simulação
 * @param incremental indica seleção incremental com referências recuperáveis
 * @param cutoffs cortes registrados por endpoint
 * @param outcome descrição do resultado
 * @param exitCode código de saída associado
 * @param started instante inicial
 * @param updated instante da última atualização
 * @param durationSeconds duração entre os instantes registrados
 * @param counts contagens por endpoint
 * @param validation contagens da validação local, quando disponíveis
 * @param notices ocorrências e orientações sanitizadas
 * @param queryHashes impressões das consultas utilizadas
 * @param batches descritores dos lotes
 */
public record ExecutionReport(
        int formatVersion,
        String runId,
        String cliVersion,
        RunIdentity identity,
        String mode,
        boolean incremental,
        Map<Endpoint, Instant> cutoffs,
        String outcome,
        int exitCode,
        Instant started,
        Instant updated,
        long durationSeconds,
        Map<Endpoint, Counts> counts,
        ValidationSummary validation,
        List<Notice> notices,
        Map<Endpoint, String> queryHashes,
        List<BatchDescriptor> batches) {
    public ExecutionReport {
        counts = Map.copyOf(counts);
        cutoffs = Map.copyOf(cutoffs);
        notices = List.copyOf(notices);
        queryHashes = Map.copyOf(queryHashes);
        batches = List.copyOf(batches);
    }

    /**
     * Contagens agregadas para um endpoint.
     *
     * @param read registros extraídos
     * @param accepted registros em lotes aceitos
     * @param rejectedLocal registros rejeitados na validação local
     * @param rejectedJe registros em lotes rejeitados pelo JE
     * @param pending registros ainda não classificados como aceitos, rejeitados ou incertos
     * @param uncertain registros em lotes de resultado incerto ou em envio
     * @param attempts tentativas de envio iniciadas
     */
    public record Counts(
            long read,
            long accepted,
            long rejectedLocal,
            long rejectedJe,
            long pending,
            long uncertain,
            long attempts) {}

    /**
     * Deriva as contagens e informações de apresentação de um manifesto.
     *
     * @param run manifesto da execução
     * @return visão para relatório
     */
    public static ExecutionReport from(RunManifest run) {
        Map<Endpoint, Counts> counts = new EnumMap<>(Endpoint.class);
        for (Endpoint endpoint : Endpoint.values()) {
            counts.put(endpoint, count(run, endpoint));
        }
        return new ExecutionReport(
                1,
                run.id(),
                run.cliVersion(),
                run.identity(),
                run.dryRun() ? "simulação" : "envio",
                run.syncState() != null,
                run.syncState() == null ? Map.of() : run.syncState().cutoffs(),
                outcome(run),
                run.exitCode(),
                run.started(),
                run.updated(),
                Duration.between(run.started(), run.updated()).getSeconds(),
                Map.copyOf(counts),
                run.validation(),
                run.notices(),
                run.queryHashes(),
                run.batches());
    }

    private static Counts count(RunManifest run, Endpoint endpoint) {
        List<BatchDescriptor> batches =
                run.batches().stream().filter(batch -> batch.endpoint() == endpoint).toList();
        long read = run.read().getOrDefault(endpoint, 0L);
        long local = run.localRejected().getOrDefault(endpoint, 0L);
        long accepted = total(batches, BatchState.ACCEPTED);
        long rejected = total(batches, BatchState.REJECTED);
        long uncertain =
                total(batches, BatchState.UNCERTAIN) + total(batches, BatchState.IN_FLIGHT);
        long pending = read - local - accepted - rejected - uncertain;
        return new Counts(
                read,
                accepted,
                local,
                rejected,
                pending,
                uncertain,
                batches.stream().mapToLong(BatchDescriptor::attempts).sum());
    }

    private static long total(List<BatchDescriptor> batches, BatchState state) {
        return batches.stream()
                .filter(batch -> batch.state() == state)
                .mapToLong(BatchDescriptor::count)
                .sum();
    }

    // Tabela explícita do contrato, sem fluxo aninhado. Responsável: manutenção do integrador.
    // Cada alternativa é verificada pelos testes de contrato/relatório.
    @SuppressWarnings("PMD.CyclomaticComplexity")
    private static String outcome(RunManifest run) {
        if (run.finishedWithHeldRecords()) {
            return run.dryRun()
                    ? "simulação com registros retidos"
                    : "concluída com registros retidos";
        }
        return switch (run.phase()) {
            case COMPLETED ->
                    run.partialHomologation() ? "concluída com pendências locais" : "concluída";
            case SIMULATED ->
                    run.partialHomologation() ? "simulação com pendências locais" : "simulação";
            case INVALID -> "rejeitada na validação local";
            case REJECTED -> "rejeitada pelo JE";
            case UNCERTAIN -> "resultado incerto / envio sem confirmação final";
            case RUNNING ->
                    run.exitCode() == 5
                            ? "resultado incerto / envio sem confirmação final"
                            : "interrompida entre envios confirmados";
            case PREPARING -> "extração em andamento ou interrompida";
            case READY, PAUSED -> "pendente";
            case EXTRACTION_FAILED -> "falhou na extração";
            case CLOSED -> "encerrada pelo operador";
        };
    }
}
