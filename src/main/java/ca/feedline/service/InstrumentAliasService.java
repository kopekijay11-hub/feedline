package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads the static instrument alias map used by {@link InstrumentExtractionService}.
 *
 * <p>Resource format: {@code {"GOLD": ["gold", "xauusd", ...], ...}}. Keys are the
 * canonical CMC MT5 symbols (uppercase). Values are admitted surface forms.
 *
 * <p>Missing or unreadable resource disables extraction (empty map) but never fails startup.
 */
@Service
public class InstrumentAliasService {

    private static final Logger log = LoggerFactory.getLogger(InstrumentAliasService.class);
    static final String RESOURCE = "static/instrument-aliases.json";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String resourceName;
    private Map<String, List<String>> aliases = Map.of();

    public InstrumentAliasService() {
        this(RESOURCE);
    }

    InstrumentAliasService(String resourceName) {
        this.resourceName = resourceName;
    }

    /**
     * Returns a defensive copy of the canonical-symbol -> surface-forms map.
     */
    public Map<String, List<String>> aliases() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : aliases.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return copy;
    }

    @PostConstruct
    void init() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(resourceName)) {
            if (is == null) {
                log.warn("{} not found; instrument extraction disabled", resourceName);
                aliases = Map.of();
                return;
            }
            Map<String, List<String>> loaded = objectMapper.readValue(is, new TypeReference<>() { });
            if (loaded == null) {
                aliases = Map.of();
                return;
            }
            Map<String, List<String>> cleaned = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> entry : loaded.entrySet()) {
                String key = entry.getKey();
                if (key == null || key.isBlank()) {
                    continue;
                }
                String canonical = key.trim().toUpperCase(Locale.ROOT);
                // Skip non-canonical-looking keys (must be uppercase ticker-like A-Z0-9)
                if (!canonical.matches("[A-Z0-9]+")) {
                    log.warn("Skipping non-canonical instrument alias key '{}'", key);
                    continue;
                }
                List<String> raw = entry.getValue();
                if (raw == null) {
                    continue;
                }
                Set<String> forms = new LinkedHashSet<>();
                for (String form : raw) {
                    if (form == null) {
                        continue;
                    }
                    String normalized = form.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.isEmpty()) {
                        forms.add(normalized);
                    }
                }
                cleaned.put(canonical, new ArrayList<>(forms));
            }
            aliases = copyOf(cleaned);
        } catch (IOException e) {
            log.warn("Failed to read {}; instrument extraction disabled", resourceName, e);
            aliases = Map.of();
        }
    }

    private static Map<String, List<String>> copyOf(Map<String, List<String>> source) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : source.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return Map.copyOf(copy);
    }
}
