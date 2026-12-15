package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic base importance score for a story cluster, plus the read-time decay
 * used for Top Stories ordering.
 *
 * <p>Inputs are signals already in the system: the highest-precedence event type present,
 * official-source presence, publisher-family breadth and instrument tags. Member count is
 * deliberately not an input: the top story is not judged by how many articles were
 * published (operator decision 2026-12-15). No model is involved.
 *
 * <p>Weights are the decision table recorded in REPORT-IMPORTANCE-SCORE.md; each constant
 * names the survey fact that set it.
 */
@Service
public class ImportanceScoreService {

    private static final Logger log = LoggerFactory.getLogger(ImportanceScoreService.class);

    public static final int VERSION = 1;

    static final String RELEASE_CALENDAR_RESOURCE = "static/release-calendar.json";

    // Survey: 41 of 3289 clustered items carry an event type, so event weight is the
    // dominant band; the rate band is set above the maximum possible non-rate base
    // (70 + 40 + 18 + 15 = 143) so any rate decision is unambiguously the top band.
    static final int EVENT_RATE_DECISION = 160;
    static final int EVENT_CENTRAL_BANK_MINUTES = 70;
    static final int EVENT_GDP_RELEASE = 50;
    static final int EVENT_EMPLOYMENT_DATA = 40;
    static final int EVENT_MERGER_ACQUISITION = 25;

    // Survey: 0 of 1163 live clusters had an official-source member, while official
    // items exist, so official presence is a strong differentiator when it happens.
    static final int OFFICIAL_SOURCE = 40;

    // Survey: family breadth p50=2, p90=3, p99=9, max=21; 6*sqrt(f-1) gives
    // diminishing returns and the cap binds only at the p99 (10 families).
    static final int BREADTH_UNIT = 6;
    static final int BREADTH_CAP = 18;

    // Survey: at most 2 distinct instruments per live cluster, cap set just above
    // that so a tag-heavy story cannot drown the event and official bands.
    static final int INSTRUMENT_UNIT = 5;
    static final int INSTRUMENT_CAP = 3;

    // Decay buckets, percent of base score by age in whole hours since lastSeenAt.
    // Calibrated for several turnovers a day: a story is full-weight for the first
    // two hours, down to 45% by 6 h, 20% by 12 h and near the floor after a day.
    static final int DECAY_FRESH_PCT = 100;
    static final int DECAY_2H_PCT = 75;
    static final int DECAY_6H_PCT = 45;
    static final int DECAY_12H_PCT = 20;
    static final int DECAY_24H_PCT = 5;
    static final int DECAY_48H_PCT = 0;

    private static final int HOUR_SECONDS = 3600;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Set<String> officials = Set.of();

    public ImportanceScoreService() {
    }

    /**
     * Test constructor: uses the supplied official-source names instead of loading the
     * release calendar resource.
     */
    public ImportanceScoreService(Set<String> officials) {
        this.officials = officials == null ? Set.of() : Set.copyOf(officials);
    }

    /**
     * What the formula reads per member. Member count is not carried: it is not an input.
     */
    public record MemberSignal(String sourceName, String wireCredit, String eventType, List<String> instruments) {
        public MemberSignal {
            instruments = instruments == null ? List.of() : List.copyOf(instruments);
        }
    }

    @PostConstruct
    void init() {
        officials = loadOfficials();
    }

    private Set<String> loadOfficials() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(RELEASE_CALENDAR_RESOURCE)) {
            if (is == null) {
                log.warn("{} not found; official-source signal disabled", RELEASE_CALENDAR_RESOURCE);
                return Set.of();
            }
            Map<String, Object> loaded = objectMapper.readValue(is, new TypeReference<>() { });
            if (loaded == null || loaded.isEmpty()) {
                return Set.of();
            }
            Set<String> names = new HashSet<>();
            for (String key : loaded.keySet()) {
                if (key != null && !key.isBlank()) {
                    names.add(key.trim());
                }
            }
            return Set.copyOf(names);
        } catch (IOException e) {
            log.warn("Failed to read {}; official-source signal disabled", RELEASE_CALENDAR_RESOURCE, e);
            return Set.of();
        }
    }

    /**
     * Deterministic base importance for one cluster. Null or empty members score the
     * floor (0).
     */
    public int baseScore(List<MemberSignal> members) {
        if (members == null || members.isEmpty()) {
            return 0;
        }
        int event = 0;
        boolean official = false;
        Set<String> families = new HashSet<>();
        Set<String> instruments = new HashSet<>();
        for (MemberSignal m : members) {
            if (m == null) {
                continue;
            }
            event = Math.max(event, eventWeight(m.eventType()));
            if (m.sourceName() != null && officials.contains(m.sourceName())) {
                official = true;
            }
            families.add(familyOf(m));
            for (String instrument : m.instruments()) {
                if (instrument != null && !instrument.isBlank()) {
                    instruments.add(instrument.trim());
                }
            }
        }
        int score = event;
        if (official) {
            score += OFFICIAL_SOURCE;
        }
        score += breadthPoints(families.size());
        score += instrumentPoints(instruments.size());
        return score;
    }

    /**
     * Read-time decay: integer buckets by age in whole hours. Age below zero is treated
     * as zero; the result is monotonic non-increasing in age.
     */
    public int decayedScore(int baseScore, Instant lastSeenAt, Instant now) {
        if (lastSeenAt == null || now == null || baseScore <= 0) {
            return Math.max(0, baseScore);
        }
        long ageSeconds = Duration.between(lastSeenAt, now).getSeconds();
        if (ageSeconds < 0) {
            ageSeconds = 0;
        }
        long hours = ageSeconds / HOUR_SECONDS;
        int pct;
        if (hours < 2) {
            pct = DECAY_FRESH_PCT;
        } else if (hours < 6) {
            pct = DECAY_2H_PCT;
        } else if (hours < 12) {
            pct = DECAY_6H_PCT;
        } else if (hours < 24) {
            pct = DECAY_12H_PCT;
        } else if (hours < 48) {
            pct = DECAY_24H_PCT;
        } else {
            pct = DECAY_48H_PCT;
        }
        return (int) ((long) baseScore * pct / 100);
    }

    static int eventWeight(String eventType) {
        if (eventType == null) {
            return 0;
        }
        return switch (eventType) {
            case "RATE_DECISION" -> EVENT_RATE_DECISION;
            case "CENTRAL_BANK_MINUTES" -> EVENT_CENTRAL_BANK_MINUTES;
            case "GDP_RELEASE" -> EVENT_GDP_RELEASE;
            case "EMPLOYMENT_DATA" -> EVENT_EMPLOYMENT_DATA;
            case "MERGER_ACQUISITION" -> EVENT_MERGER_ACQUISITION;
            default -> 0;
        };
    }

    private static String familyOf(MemberSignal m) {
        String wire = m.wireCredit();
        if (wire != null && !wire.isBlank()) {
            return wire.trim();
        }
        String name = m.sourceName();
        return name == null ? "" : name.trim();
    }

    static int breadthPoints(int families) {
        if (families <= 1) {
            return 0;
        }
        return Math.min(BREADTH_CAP, BREADTH_UNIT * isqrt(families - 1));
    }

    static int instrumentPoints(int instruments) {
        if (instruments <= 0) {
            return 0;
        }
        return Math.min(INSTRUMENT_UNIT * INSTRUMENT_CAP, INSTRUMENT_UNIT * instruments);
    }

    private static int isqrt(int n) {
        if (n <= 0) {
            return 0;
        }
        int root = 1;
        while ((root + 1) * (root + 1) <= n) {
            root++;
        }
        return root;
    }
}
