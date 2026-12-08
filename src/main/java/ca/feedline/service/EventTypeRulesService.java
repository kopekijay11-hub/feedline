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
 * Loads the static event-type rules used by {@link EventTypeClassificationService}.
 *
 * <p>Resource format:
 * <pre>
 * {"precedence": ["TYPE_A", ...], "rules": {"TYPE_A": ["phrase", ...], ...}}
 * </pre>
 * Keys are canonical UPPER_SNAKE type names. Values are admitted surface phrases.
 *
 * <p>Missing or unreadable resource disables classification (empty rules) but never fails startup.
 */
@Service
public class EventTypeRulesService {

    private static final Logger log = LoggerFactory.getLogger(EventTypeRulesService.class);
    static final String RESOURCE = "static/event-type-rules.json";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String resourceName;
    private List<String> precedence = List.of();
    private Map<String, List<String>> rules = Map.of();

    public EventTypeRulesService() {
        this(RESOURCE);
    }

    EventTypeRulesService(String resourceName) {
        this.resourceName = resourceName;
    }

    /**
     * Returns a defensive copy of the canonical-type -> trigger-phrases map.
     */
    public Map<String, List<String>> rules() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : rules.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return copy;
    }

    /**
     * Returns a defensive copy of the precedence list (highest precedence first).
     */
    public List<String> precedence() {
        return List.copyOf(precedence);
    }

    @PostConstruct
    void init() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(resourceName)) {
            if (is == null) {
                log.warn("{} not found; event type classification disabled", resourceName);
                rules = Map.of();
                precedence = List.of();
                return;
            }
            Map<String, Object> loaded = objectMapper.readValue(is, new TypeReference<>() { });
            if (loaded == null) {
                rules = Map.of();
                precedence = List.of();
                return;
            }
            Map<String, List<String>> cleanedRules = parseRules(loaded.get("rules"));
            List<String> cleanedPrecedence = parsePrecedence(loaded.get("precedence"), cleanedRules.keySet());
            Map<String, List<String>> orderedRules = new LinkedHashMap<>();
            for (String key : cleanedPrecedence) {
                List<String> v = cleanedRules.get(key);
                if (v != null) {
                    orderedRules.put(key, v);
                }
            }
            for (Map.Entry<String, List<String>> e : cleanedRules.entrySet()) {
                if (!orderedRules.containsKey(e.getKey())) {
                    orderedRules.put(e.getKey(), e.getValue());
                }
            }
            rules = copyOf(orderedRules);
            precedence = List.copyOf(cleanedPrecedence);
        } catch (IOException e) {
            log.warn("Failed to read {}; event type classification disabled", resourceName, e);
            rules = Map.of();
            precedence = List.of();
        }
    }

    private Map<String, List<String>> parseRules(Object rawRulesObj) {
        Map<String, List<String>> cleaned = new LinkedHashMap<>();
        if (!(rawRulesObj instanceof Map<?, ?> rawMap)) {
            return cleaned;
        }
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            Object keyObj = entry.getKey();
            if (!(keyObj instanceof String key) || key.isBlank()) {
                continue;
            }
            String canonical = key.trim().toUpperCase(Locale.ROOT);
            if (!canonical.matches("[A-Z0-9_]+")) {
                log.warn("Skipping non-canonical event type key '{}'", key);
                continue;
            }
            Object valueObj = entry.getValue();
            if (!(valueObj instanceof List<?> rawList)) {
                continue;
            }
            Set<String> forms = new LinkedHashSet<>();
            for (Object formObj : rawList) {
                if (!(formObj instanceof String form)) {
                    continue;
                }
                String normalized = form.trim().toLowerCase(Locale.ROOT);
                if (!normalized.isEmpty()) {
                    forms.add(normalized);
                }
            }
            cleaned.put(canonical, new ArrayList<>(forms));
        }
        return cleaned;
    }

    private static List<String> parsePrecedence(Object rawPrecedenceObj, Set<String> knownKeys) {
        List<String> out = new ArrayList<>();
        if (!(rawPrecedenceObj instanceof List<?> rawList)) {
            // default: rule key order not guaranteed; return empty and let caller handle
            out.addAll(knownKeys);
            return out;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : rawList) {
            if (!(item instanceof String s)) {
                continue;
            }
            String canonical = s.trim().toUpperCase(Locale.ROOT);
            if (canonical.isEmpty()) {
                continue;
            }
            if (!knownKeys.contains(canonical)) {
                log.warn("Dropping precedence entry '{}' not present as rule key", s);
                continue;
            }
            if (seen.add(canonical)) {
                out.add(canonical);
            }
        }
        // append any rule keys missing from precedence, preserving rule order
        for (String key : knownKeys) {
            if (seen.add(key)) {
                log.warn("Rule key '{}' missing from precedence; appending at end", key);
                out.add(key);
            }
        }
        return out;
    }

    private static Map<String, List<String>> copyOf(Map<String, List<String>> source) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : source.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return java.util.Collections.unmodifiableMap(copy);
    }
}
