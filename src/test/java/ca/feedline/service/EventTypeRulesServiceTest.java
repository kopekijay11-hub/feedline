package ca.feedline.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EventTypeRulesServiceTest {

    private static final List<String> EXPECTED_PRECEDENCE = List.of(
            "RATE_DECISION",
            "CENTRAL_BANK_MINUTES",
            "GDP_RELEASE",
            "EMPLOYMENT_DATA",
            "MERGER_ACQUISITION"
    );

    @Test
    void loadsExactlyTheAdmittedTypesInRecordedPrecedence() {
        EventTypeRulesService service = new EventTypeRulesService();
        service.init();

        Map<String, List<String>> rules = service.rules();
        assertThat(rules.keySet()).containsExactlyElementsOf(EXPECTED_PRECEDENCE);
        assertThat(service.precedence()).containsExactlyElementsOf(EXPECTED_PRECEDENCE);
        assertThat(rules.values()).allSatisfy(forms -> assertThat(forms).isNotEmpty());
    }

    @Test
    void noTriggerPhraseMapsToMoreThanOneType() {
        EventTypeRulesService service = new EventTypeRulesService();
        service.init();

        Map<String, Set<String>> phraseToTypes = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : service.rules().entrySet()) {
            for (String phrase : e.getValue()) {
                phraseToTypes.computeIfAbsent(phrase, k -> new HashSet<>()).add(e.getKey());
            }
        }
        assertThat(phraseToTypes.values()).allSatisfy(types -> assertThat(types).hasSize(1));
    }

    @Test
    void missingResourceYieldsEmptyRulesWithoutFailure() {
        EventTypeRulesService service = new EventTypeRulesService("static/no-such-event-type-rules.json");
        service.init();

        assertThat(service.rules()).isEmpty();
        assertThat(service.precedence()).isEmpty();
    }
}
