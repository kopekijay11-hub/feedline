package ca.feedline.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InstrumentExtractionServiceTest {

    private final InstrumentExtractionService extractor = new InstrumentExtractionService(Map.of(
            "GOLD", List.of("gold", "xauusd", "xau/usd"),
            "SILVER", List.of("silver", "xagusd"),
            "EURUSD", List.of("eurusd", "eur/usd", "eur-usd"),
            "USOIL", List.of("wti", "us crude"),
            "UKOIL", List.of("brent", "brent crude")
    ));

    @Test
    void goldWordBoundaryMatchesGoldButNotGolden() {
        assertThat(extractor.extract("Gold rebounds after sell-off", null)).containsExactly("GOLD");
        assertThat(extractor.extract("Golden Globes nominations announced", null)).isEmpty();
    }

    @Test
    void ambiguousFormIsExcluded() {
        InstrumentExtractionService ambiguous = new InstrumentExtractionService(Map.of(
                "USOIL", List.of("oil", "wti"),
                "UKOIL", List.of("oil", "brent")
        ));

        assertThat(ambiguous.extract("Oil prices surge", null)).isEmpty();
        assertThat(ambiguous.extract("Brent crude rises", null)).containsExactly("UKOIL");
        assertThat(ambiguous.ambiguousAliases()).containsExactly("oil");
    }

    @Test
    void tickerFormMatches() {
        assertThat(extractor.extract("EUR/USD trades higher", null)).containsExactly("EURUSD");
        assertThat(extractor.extract("XAU/USD holds steady", null)).containsExactly("GOLD");
    }

    @Test
    void caseInsensitive() {
        assertThat(extractor.extract("GOLD spikes on inflation fears", null)).containsExactly("GOLD");
        assertThat(extractor.extract("eUr/uSd rebounds", null)).containsExactly("EURUSD");
    }

    @Test
    void emptyOrBlankTextReturnsEmpty() {
        assertThat(extractor.extract(null, null)).isEmpty();
        assertThat(extractor.extract("", "")).isEmpty();
        assertThat(extractor.extract("   ", "  ")).isEmpty();
    }

    @Test
    void versionIsOne() {
        assertThat(InstrumentExtractionService.VERSION).isEqualTo(1);
    }
}
