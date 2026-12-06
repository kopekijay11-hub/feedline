package ca.feedline.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SearchQueryBuilder {

    private static final int MAX_TOKENS = 8;
    private static final int MAX_TERMS = 40;

    private SearchQueryBuilder() {
    }

    public static String build(String q, Map<String, List<String>> expansions) {
        if (q == null || q.isBlank()) {
            return null;
        }
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        String[] rawTokens = q.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        int tokens = 0;
        for (String raw : rawTokens) {
            if (raw.length() < 2) {
                continue;
            }
            if (tokens >= MAX_TOKENS) {
                break;
            }
            tokens++;
            terms.add(raw);
            if (expansions != null) {
                List<String> extra = expansions.get(raw);
                if (extra != null) {
                    for (String e : extra) {
                        String clean = e.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                        if (clean.length() >= 2) {
                            terms.add(clean);
                        }
                    }
                }
            }
        }
        if (terms.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String term : terms) {
            if (parts.size() >= MAX_TERMS * 2) {
                break;
            }
            parts.add(term);
            parts.add(term + ":*");
        }
        return String.join(" | ", parts);
    }
}
