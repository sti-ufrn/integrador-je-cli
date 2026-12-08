package br.ufrn.sti.je.application.model;

/** Limites da chamada atual, independentes do tamanho e do histórico dos lotes. */
public record DeliveryOptions(int parallelism, long intervalMillis) {
    public DeliveryOptions {
        if (parallelism < 1
                || parallelism > 100
                || intervalMillis < 0
                || intervalMillis > 86_400_000L) {
            throw invalid();
        }
    }

    public static DeliveryOptions parse(String parallelism, String interval, RunIdentity identity) {
        String duration = interval == null ? (identity.mecHomologation() ? "1s" : "0s") : interval;
        if (!parallelism.matches("[0-9]{1,3}") || !duration.matches("[0-9]{1,8}(ms|s)")) {
            throw invalid();
        }
        long value = Long.parseLong(duration.replace("ms", "").replace("s", ""));
        return new DeliveryOptions(
                Integer.parseInt(parallelism), duration.endsWith("ms") ? value : value * 1000);
    }

    private static OperationException invalid() {
        return new OperationException(
                "DELIVERY_OPTIONS",
                "Use --parallelism de 1 a 100 e --batch-interval em s ou ms, de 0s a 86400s.",
                2);
    }
}
