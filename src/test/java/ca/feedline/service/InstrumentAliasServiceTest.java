package ca.feedline.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class InstrumentAliasServiceTest {

    private static final Set<String> EXPECTED_39 = Set.of(
            "AUDCAD", "AUDUSD", "CADCHF", "CADJPY", "CADNOK", "CADSEK",
            "COPPER", "CORN",
            "EURCAD", "EURUSD",
            "FEEDBEEF",
            "GASOLINE", "GBPCAD", "GBPUSD", "GER40", "GOLD",
            "HEATOIL",
            "JPN225",
            "LEANHOGS", "LIVEBEEF", "LSGOIL",
            "NDAQ100", "NZDCAD", "NZDUSD",
            "PALLADIUM", "PLATINUM",
            "SILVER", "SOYBEAN", "SPX500",
            "UK100", "UKOIL", "US2000", "US30", "USDCAD", "USDCHF", "USDJPY", "USNATGAS", "USOIL",
            "WHEAT"
    );

    @Test
    void loadsExactlyThe39CanonicalKeys() {
        InstrumentAliasService service = new InstrumentAliasService();
        service.init();

        Map<String, List<String>> aliases = service.aliases();
        assertThat(aliases.keySet()).containsExactlyInAnyOrderElementsOf(EXPECTED_39);
        assertThat(aliases).hasSize(39);
        assertThat(aliases.values()).allSatisfy(forms -> assertThat(forms).isNotEmpty());
    }

    @Test
    void containsNoXaKey() {
        InstrumentAliasService service = new InstrumentAliasService();
        service.init();

        assertThat(service.aliases().keySet()).noneMatch(k -> k.contains("XA"));
        // but XAUUSD must be present as a surface form mapping to GOLD
        assertThat(service.aliases().get("GOLD")).contains("xauusd");
        assertThat(service.aliases().get("SILVER")).contains("xagusd");
    }

    @Test
    void missingResourceYieldsEmptyMapWithoutFailure() {
        InstrumentAliasService service = new InstrumentAliasService("static/no-such-instrument-aliases.json");
        service.init();

        assertThat(service.aliases()).isEmpty();
    }
}
