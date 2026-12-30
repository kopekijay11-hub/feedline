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
        List<String> admitted = List.of(
                "We Work Remotely",
                "Canada Job Bank",
                "Canada Job Bank Ottawa",
                "Canada Job Bank Software",
                "Canada Job Bank Remote",
                "Canada Job Bank Ottawa Remote");
        for (String name : admitted) {
            assertThat(configured).contains(name);
            assertThat(categories.get(name)).isEqualTo("Jobs");
        }
        assertThat(configured).doesNotContain("Himalaya");
        assertThat(categories).doesNotContainKey("Himalaya");
        assertThat(categories.values()).contains("Jobs");
    }

    @Test
    void ottawaAndSoftwareJobSourcesHaveExpectedTagsAndGeneralCadence() throws Exception {
        Map<String, Object> root = loadYamlRoot();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sources = (List<Map<String, Object>>)
                ((Map<String, Object>) root.get("feed")).get("sources");
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Map<String, Object> s : sources) {
            byName.put((String) s.get("name"), s);
        }

        // Existing 2 base job sources remain untouched.
        assertThat(byName.get("We Work Remotely").get("url")).isEqualTo("https://weworkremotely.com/remote-jobs.rss");
        assertThat(byName.get("Canada Job Bank").get("url")).isEqualTo("https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed");
        assertThat(byName).doesNotContainKey("Himalaya");

        Map<String, Object> ottawa = byName.get("Canada Job Bank Ottawa");
        assertThat(ottawa).isNotNull();
        assertThat(ottawa.get("url")).isEqualTo("https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409");
        assertThat(ottawa.get("enabled")).isEqualTo(Boolean.TRUE);
        assertThat(ottawa.get("tags")).isEqualTo(List.of("OTTAWA"));
        assertThat(ottawa.get("cadence-class")).isNull();

        Map<String, Object> software = byName.get("Canada Job Bank Software");
        assertThat(software).isNotNull();
        assertThat(software.get("url")).isEqualTo("https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?searchstring=software");
        assertThat(software.get("enabled")).isEqualTo(Boolean.TRUE);
        assertThat(software.get("tags")).isEqualTo(List.of("SOFTWARE"));
        assertThat(software.get("cadence-class")).isNull();
    }

    @Test
    void remoteJobSourcesHaveExpectedTagsAndGeneralCadence() throws Exception {
        Map<String, Object> root = loadYamlRoot();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sources = (List<Map<String, Object>>)
                ((Map<String, Object>) root.get("feed")).get("sources");
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Map<String, Object> s : sources) {
            byName.put((String) s.get("name"), s);
        }

        Map<String, Object> remote = byName.get("Canada Job Bank Remote");
        assertThat(remote).isNotNull();
        assertThat(remote.get("url")).isEqualTo("https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?fskl=15141");
        assertThat(remote.get("enabled")).isEqualTo(Boolean.TRUE);
        assertThat(remote.get("tags")).isEqualTo(List.of("REMOTE"));
        assertThat(remote.get("cadence-class")).isNull();

        Map<String, Object> ottawaRemote = byName.get("Canada Job Bank Ottawa Remote");
        assertThat(ottawaRemote).isNotNull();
        assertThat(ottawaRemote.get("url")).isEqualTo("https://www.jobbank.gc.ca/jobsearch/feed/jobSearchRSSfeed?mid=22409&fskl=15141");
        assertThat(ottawaRemote.get("enabled")).isEqualTo(Boolean.TRUE);
        assertThat(ottawaRemote.get("tags")).isEqualTo(List.of("OTTAWA", "REMOTE"));
        assertThat(ottawaRemote.get("cadence-class")).isNull();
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
