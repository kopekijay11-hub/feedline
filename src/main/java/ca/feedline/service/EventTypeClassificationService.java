package ca.feedline.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic event-type classification from item text using a static rules map.
 *
 * <p>Matching is case-insensitive and uses word-boundary guards around each phrase
 * so that e.g. "merger" matches but not as part of a longer token. A phrase that maps
 * to more than one event type is excluded from matching (conservative: no label beats
 * a wrong label). Types are evaluated in precedence order; the first match wins.
 */
@Service
public class EventTypeClassificationService {

    private static final Logger log = LoggerFactory.getLogger(EventTypeClassificationService.class);

    public static final int VERSION = 1;

    private final List<CompiledType> compiledByPrecedence;
    private final List<String> ambiguousPhrases;

    @org.springframework.beans.factory.annotation.Autowired
    public EventTypeClassificationService(EventTypeRulesService rulesService) {
        this(rulesService == null ? Map.of() : rulesService.rules(),
             rulesService == null ? List.of() : rulesService.precedence());
    }

    EventTypeClassificationService(Map<String, List<String>> rulesByType, List<String> precedence) {
        Map<String, List<String>> safeRules = rulesByType == null ? Map.of() : rulesByType;
        List<String> safePrecedence = precedence == null ? List.of() : precedence;

        // Build phrase -> types map to detect ambiguity across types.
        Map<String, Set<String>> phraseToTypes = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : safeRules.entrySet()) {
            String type = canonicalType(entry.getKey());
            if (type == null) {
                continue;
            }
            List<String> phrases = entry.getValue();
            if (phrases == null) {
                continue;
            }
            for (String phrase : phrases) {
                String normalized = normalizePhrase(phrase);
                if (normalized.isEmpty()) {
                    continue;
                }
                phraseToTypes.computeIfAbsent(normalized, k -> new LinkedHashSet<>()).add(type);
            }
        }

        Set<String> ambiguous = new LinkedHashSet<>();
        for (Map.Entry<String, Set<String>> entry : phraseToTypes.entrySet()) {
            if (entry.getValue().size() != 1) {
                ambiguous.add(entry.getKey());
                log.warn("Event type phrase '{}' maps to multiple types {}; excluding from classification",
                        entry.getKey(), entry.getValue());
            }
        }
        List<String> ambiguousList = new ArrayList<>(ambiguous);
        Collections.sort(ambiguousList);
        this.ambiguousPhrases = List.copyOf(ambiguousList);

        // Determine evaluation order: precedence first, then any remaining rule keys.
        List<String> orderedTypes = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String t : safePrecedence) {
            String canonical = canonicalType(t);
            if (canonical != null && safeRules.containsKey(canonical) && seen.add(canonical)) {
                orderedTypes.add(canonical);
            }
        }
        for (String t : safeRules.keySet()) {
            String canonical = canonicalType(t);
            if (canonical != null && seen.add(canonical)) {
                orderedTypes.add(canonical);
            }
        }

        List<CompiledType> compiled = new ArrayList<>();
        for (String type : orderedTypes) {
            List<String> phrases = safeRules.get(type);
            if (phrases == null) {
                continue;
            }
            List<CompiledPhrase> compiledPhrases = new ArrayList<>();
            Set<String> seenPhrases = new LinkedHashSet<>();
            for (String phrase : phrases) {
                String normalized = normalizePhrase(phrase);
                if (normalized.isEmpty() || ambiguous.contains(normalized) || !seenPhrases.add(normalized)) {
                    continue;
                }
                Pattern pattern = Pattern.compile("(?<!\\w)" + Pattern.quote(normalized) + "(?!\\w)",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                compiledPhrases.add(new CompiledPhrase(normalized, pattern));
            }
            if (!compiledPhrases.isEmpty()) {
                compiled.add(new CompiledType(type, List.copyOf(compiledPhrases)));
            }
        }
        this.compiledByPrecedence = List.copyOf(compiled);
    }

    /**
     * Returns one admitted event type or {@code ""} (NONE). Null/blank inputs yield {@code ""}.
     */
    public String classify(String title, String summary) {
        String t = title == null ? "" : title;
        String s = summary == null ? "" : summary;
        if (t.isBlank() && s.isBlank()) {
            return "";
        }
        String text = t + " " + s;
        for (CompiledType type : compiledByPrecedence) {
            for (CompiledPhrase phrase : type.phrases) {
                if (phrase.pattern.matcher(text).find()) {
                    return type.type;
                }
            }
        }
        return "";
    }

    /**
     * Phrases excluded because they mapped to more than one event type.
     */
    public List<String> ambiguousPhrases() {
        return List.copyOf(ambiguousPhrases);
    }

    private static String canonicalType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String canonical = raw.trim().toUpperCase(Locale.ROOT);
        if (!canonical.matches("[A-Z0-9_]+")) {
            return null;
        }
        return canonical;
    }

    private static String normalizePhrase(String phrase) {
        if (phrase == null) {
            return "";
        }
        return phrase.trim().toLowerCase(Locale.ROOT);
    }

    private static final class CompiledType {
        private final String type;
        private final List<CompiledPhrase> phrases;

        private CompiledType(String type, List<CompiledPhrase> phrases) {
            this.type = type;
            this.phrases = phrases;
        }
    }

    private static final class CompiledPhrase {
        private final Pattern pattern;

        private CompiledPhrase(String phrase, Pattern pattern) {
            this.pattern = pattern;
        }
    }
}
