package br.ufrn.sti.je.application.model;

/**
 * Configuração aplicada a uma execução do integrador.
 *
 * @param identity contexto institucional e de destino
 * @param batchSize quantidade máxima de registros por lote, de 1 a 100
 * @param cliVersion versão da aplicação registrada no manifesto
 * @param delivery limites de simultaneidade e intervalo da chamada
 */
public record RunSettings(
        RunIdentity identity, int batchSize, String cliVersion, DeliveryOptions delivery) {
    public RunSettings(RunIdentity identity, int batchSize, String cliVersion) {
        this(identity, batchSize, cliVersion, DeliveryOptions.parse("1", null, identity));
    }

    public RunSettings withDelivery(String parallelism, String interval) {
        return new RunSettings(
                identity,
                batchSize,
                cliVersion,
                DeliveryOptions.parse(parallelism, interval, identity));
    }

    public RunSettings {
        if (batchSize < 1 || batchSize > 100) {
            throw new OperationException(
                    "BATCH_SIZE", "O lote deve conter entre 1 e 100 registros.", 2);
        }
    }
}
