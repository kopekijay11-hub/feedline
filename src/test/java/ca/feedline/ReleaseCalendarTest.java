package ca.feedline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseCalendarTest {

    private static final Set<String> OFFICIAL_SOURCES = Set.of(
            "Federal Reserve Press Releases",
            "Bank of Canada Press Releases",
            "ECB Press Releases",
            "Bank of England News",
            "Bank of Japan News",
            "SNB News",
            "RBA Media Releases"
    );

    private Map<String, Map<String, Object>> loadCalendar() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("static/release-calendar.json")) {
            assertThat(is).as("static/release-calendar.json must exist").isNotNull();
            return mapper.readValue(is, new TypeReference<>() {});
        }
    }

    @Test
    void calendarCoversExactlyTheOfficialSources() throws Exception {
        Map<String, Map<String, Object>> calendar = loadCalendar();

        assertThat(calendar.keySet()).containsExactlyInAnyOrderElementsOf(OFFICIAL_SOURCES);
    }

    @Test
    void everyIntervalIsIntegerInRangeAndHasNote() throws Exception {
        Map<String, Map<String, Object>> calendar = loadCalendar();

        assertThat(calendar).hasSize(OFFICIAL_SOURCES.size());
        for (Map.Entry<String, Map<String, Object>> entry : calendar.entrySet()) {
            Object interval = entry.getValue().get("intervalDays");
            assertThat(interval)
                    .as("intervalDays for %s must be an integer", entry.getKey())
                    .isInstanceOf(Integer.class);
            assertThat((Integer) interval)
                    .as("intervalDays for %s must be within [7, 90]", entry.getKey())
                    .isBetween(7, 90);

            Object note = entry.getValue().get("note");
            assertThat(note)
                    .as("note for %s must be a non-blank string", entry.getKey())
                    .isInstanceOf(String.class);
            assertThat((String) note)
                    .as("note for %s must be non-blank", entry.getKey())
                    .isNotBlank();
        }
    }
}
