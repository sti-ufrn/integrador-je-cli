package br.ufrn.sti.je.adapter.out.je;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ResponsePrivacyTest {
    private final ResponsePrivacy privacy =
            new ResponsePrivacy(
                    new JeSettings(
                            URI.create("https://example.invalid"),
                            "alpha",
                            "beta+test",
                            "test",
                            Duration.ofHours(1),
                            Duration.ofSeconds(30)),
                    "issued");

    @Test
    void removesNestedAndEscapedSecretsWithoutLosingTheOtherFields() {
        String raw =
                "{\"accessToken\":[{\"value\":\"ab]cd\"}], \"detail\":\"CPF 123\","
                        + " \"s\\u0065nha\":\"opaque\", \"x\":\"a\\u006cpha\"}";
        assertThat(privacy.body(raw))
                .contains("\"detail\":\"CPF 123\"")
                .doesNotContain("ab]cd", "opaque", "alpha", "006c");
        assertThat(privacy.body("Token={\"a\":\"hidden\"")).doesNotContain("hidden");
        assertThat(privacy.body("beta%2Btest beta+test issued Basic opaque eyJabc.abc.def"))
                .doesNotContain("beta", "issued", "opaque", "eyJ");
        String text = "{\"detail\": \"exemplo\\ncom aspas \\\"texto\\\"\"}\n";
        assertThat(privacy.body(text)).isEqualTo(text);
    }
}
