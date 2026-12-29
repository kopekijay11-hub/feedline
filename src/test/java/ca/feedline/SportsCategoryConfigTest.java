package ca.feedline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SportsCategoryConfigTest {

    @Test
    void admittedSportSourcesAreConfiguredAndMappedToSportsCategory() throws Exception {
        Map<String, Object> root = loadYamlRoot();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sources = (List<Map<String, Object>>)
                ((Map<String, Object>) root.get("feed")).get("sources");
        Map<String, String> categories = loadCategories();

        Map<String, Map<String, Object>> byName = new HashMap<>();
        for (Map<String, Object> s : sources) {
            byName.put((String) s.get("name"), s);
        }
        Map<String, String> expectedLeagueTag = Map.of(
                "ESPN NHL", "NHL",
                "ESPN NBA", "NBA",
                "ESPN NFL", "NFL",
                "ESPN MLB", "MLB",
                "ESPN Golf", "GOLF",
                "BBC Sport", "SOCCER");
        for (Map.Entry<String, String> e : expectedLeagueTag.entrySet()) {
            String name = e.getKey();
            assertThat(byName).containsKey(name);
            assertThat(categories.get(name)).isEqualTo("Sports");
            Map<String, Object> cfg = byName.get(name);
            assertThat(cfg.get("enabled")).isEqualTo(Boolean.TRUE);
            @SuppressWarnings("unchecked")
            List<String> tags = (List<String>) cfg.get("tags");
            assertThat(tags).containsExactly(e.getValue());
            // No explicit cadence-class -> general (300s) via Sports category fallback.
            assertThat(cfg.get("cadence-class")).isNull();
        }
        assertThat(categories.values()).contains("Sports");
    }

    private Map<String, Object> loadYamlRoot() throws Exception {
        Yaml yaml = new Yaml();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            return yaml.load(is);
        }
    }

    private Map<String, String> loadCategories() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("static/categories.json")) {
            return mapper.readValue(is, new TypeReference<>() {});
        }
    }
}
