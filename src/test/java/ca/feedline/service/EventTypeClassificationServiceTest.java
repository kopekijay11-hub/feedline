package ca.feedline.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EventTypeClassificationServiceTest {

    private final EventTypeClassificationService classifier = new EventTypeClassificationService(
            Map.of(
                    "RATE_DECISION", List.of("maintains the policy rate", "raises the policy rate", "cuts the policy rate"),
                    "CENTRAL_BANK_MINUTES", List.of("minutes of the board's discount rate meetings", "fomc minutes"),
                    "GDP_RELEASE", List.of("gross domestic product"),
                    "EMPLOYMENT_DATA", List.of("labour force survey", "nonfarm payrolls", "payroll employment"),
                    "MERGER_ACQUISITION", List.of("acquisition", "merger", "agreed to acquire", "in talks to buy")
            ),
            List.of("RATE_DECISION", "CENTRAL_BANK_MINUTES", "GDP_RELEASE", "EMPLOYMENT_DATA", "MERGER_ACQUISITION")
    );

    @Test
    void rateDecisionPhraseMatches() {
        assertThat(classifier.classify("Bank of Canada maintains the policy rate at 2¼%", null))
                .isEqualTo("RATE_DECISION");
    }

    @Test
    void wordBoundaryDoesNotMatchBareRates() {
        EventTypeClassificationService c = new EventTypeClassificationService(
                Map.of("RATE_DECISION", List.of("rate decision")),
                List.of("RATE_DECISION"));
        assertThat(c.classify("Mortgage rates rise as bond yields climb", null)).isEmpty();
        assertThat(c.classify("The central bank rate decision is due", null)).isEqualTo("RATE_DECISION");
    }

    @Test
    void ambiguousPhraseExcluded() {
        EventTypeClassificationService ambiguous = new EventTypeClassificationService(
                Map.of(
                        "RATE_DECISION", List.of("policy update"),
                        "CENTRAL_BANK_MINUTES", List.of("policy update")
                ),
                List.of("RATE_DECISION", "CENTRAL_BANK_MINUTES"));

        assertThat(ambiguous.classify("Central bank issues policy update", null)).isEmpty();
        assertThat(ambiguous.ambiguousPhrases()).containsExactly("policy update");
    }

    @Test
    void precedenceFirstMatchWins() {
        EventTypeClassificationService c = new EventTypeClassificationService(
                Map.of(
                        "MERGER_ACQUISITION", List.of("acquisition"),
                        "RATE_DECISION", List.of("rate decision")
                ),
                List.of("RATE_DECISION", "MERGER_ACQUISITION"));
        // contains both signals; higher-precedence RATE_DECISION wins
        assertThat(c.classify("Rate decision followed by bank acquisition talk", null))
                .isEqualTo("RATE_DECISION");
    }

    @Test
    void emptyOrBlankTextReturnsEmpty() {
        assertThat(classifier.classify(null, null)).isEmpty();
        assertThat(classifier.classify("", "")).isEmpty();
        assertThat(classifier.classify("   ", "  ")).isEmpty();
    }

    @Test
    void versionIsOne() {
        assertThat(EventTypeClassificationService.VERSION).isEqualTo(1);
    }
}
