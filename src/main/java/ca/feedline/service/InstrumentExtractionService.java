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
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Deterministic instrument extraction from item text using a static alias map.
 *
 * <p>Matching is case-insensitive and uses word-boundary guards around each alias
 * form so that e.g. "gold" matches but "golden" does not. An alias that maps to
 * more than one canonical symbol is excluded from matching (conservative: no tag
 * beats a wrong tag).
 */
@Service
public class InstrumentExtractionService {

    private static final Logger log = LoggerFactory.getLogger(InstrumentExtractionService.class);

    public static final int VERSION = 1;

    private final List<CompiledAlias> compiled;
    private final List<String> ambiguousAliases;

    @org.springframework.beans.factory.annotation.Autowired
    public InstrumentExtractionService(InstrumentAliasService aliasService) {
        this(aliasService == null ? Map.of() : aliasService.aliases());
    }

    InstrumentExtractionService(Map<String, List<String>> aliasesBySymbol) {
        Map<String, List<String>> safe = aliasesBySymbol == null ? Map.of() : aliasesBySymbol;
        Map<String, Set<String>> aliasToSymbols = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : safe.entrySet()) {
            String symbol = entry.getKey();
            if (symbol == null || symbol.isBlank()) {
                continue;
            }
            String canonical = symbol.trim().toUpperCase(Locale.ROOT);
            List<String> forms = entry.getValue();
            if (forms == null) {
                continue;
            }
            for (String form : forms) {
                if (form == null) {
                    continue;
                }
                String normalized = form.trim().toLowerCase(Locale.ROOT);
                if (normalized.isEmpty()) {
                    continue;
                }
                aliasToSymbols.computeIfAbsent(normalized, k -> new LinkedHashSet<>()).add(canonical);
            }
        }

        List<String> ambiguous = new ArrayList<>();
        List<CompiledAlias> ok = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : aliasToSymbols.entrySet()) {
            String form = entry.getKey();
            Set<String> symbols = entry.getValue();
            if (symbols.size() != 1) {
                ambiguous.add(form);
                log.warn("Instrument alias '{}' maps to multiple symbols {}; excluding from extraction", form, symbols);
                continue;
            }
            String symbol = symbols.iterator().next();
            Pattern pattern = Pattern.compile("(?<!\\w)" + Pattern.quote(form) + "(?!\\w)",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            ok.add(new CompiledAlias(form, symbol, pattern));
        }
        Collections.sort(ambiguous);
        this.ambiguousAliases = List.copyOf(ambiguous);
        this.compiled = List.copyOf(ok);
    }

    /**
     * Returns sorted, deduped canonical symbols found in {@code title + " " + summary}.
     * Null/blank inputs yield an empty list.
     */
    public List<String> extract(String title, String summary) {
        String t = title == null ? "" : title;
        String s = summary == null ? "" : summary;
        if (t.isBlank() && s.isBlank()) {
            return List.of();
        }
        String text = t + " " + s;
        TreeSet<String> found = new TreeSet<>();
        for (CompiledAlias alias : compiled) {
            if (alias.pattern.matcher(text).find()) {
                found.add(alias.symbol);
            }
        }
        if (found.isEmpty()) {
            return List.of();
        }
        return List.copyOf(found);
    }

    /**
     * Alias forms excluded because they mapped to more than one canonical symbol.
     */
    public List<String> ambiguousAliases() {
        return List.copyOf(ambiguousAliases);
    }

    private static final class CompiledAlias {
        private final String symbol;
        private final Pattern pattern;

        private CompiledAlias(String form, String symbol, Pattern pattern) {
            this.symbol = symbol;
            this.pattern = pattern;
        }
    }
}
