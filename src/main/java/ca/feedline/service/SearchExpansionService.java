package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class SearchExpansionService {

    private static final Logger log = LoggerFactory.getLogger(SearchExpansionService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Map<String, List<String>> expansions = Map.of();

    public SearchExpansionService() {
    }

    public Map<String, List<String>> expansions() {
        return new LinkedHashMap<>(expansions);
    }

    @PostConstruct
    void init() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("static/search-topics.json")) {
            if (is == null) {
                log.warn("static/search-topics.json not found; search expansion disabled");
                expansions = Map.of();
                return;
            }
            Map<String, List<String>> loaded = objectMapper.readValue(is, new TypeReference<>() {});
            if (loaded == null) {
                expansions = Map.of();
                return;
            }
            Map<String, List<String>> lowered = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> entry : loaded.entrySet()) {
                if (entry.getKey() == null) {
                    continue;
                }
                List<String> values = entry.getValue() == null ? List.of() : List.copyOf(entry.getValue());
                lowered.put(entry.getKey().toLowerCase(Locale.ROOT), values);
            }
            expansions = Map.copyOf(lowered);
        } catch (IOException e) {
            log.warn("Failed to read static/search-topics.json; search expansion disabled", e);
            expansions = Map.of();
        }
    }
}
