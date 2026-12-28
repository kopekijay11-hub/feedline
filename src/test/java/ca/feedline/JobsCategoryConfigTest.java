package ca.feedline;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class JobsCategoryConfigTest {

    @Test
    void admittedJobSourcesAreConfiguredAndMappedToJobsCategory() throws Exception {
        Map<String, Object> root = loadYamlRoot();
        List<Map<String, Object>> sources = (List<Map<String, Object>>)
                ((Map<String, Object>) root.get("feed")).get("sources");
        Map<String, String> categories = loadCategories();

        Set<String> configured = new HashSet<>();
        for (Map<String, Object> s : sources) {
            configured.add((String) s.get("name"));
        }
        List<String> admitted = List.of("We Work Remotely", "Canada Job Bank", "Himalaya");
        for (String name : admitted) {
            assertThat(configured).contains(name);
            assertThat(categories.get(name)).isEqualTo("Jobs");
        }
        assertThat(categories.values()).contains("Jobs");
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
