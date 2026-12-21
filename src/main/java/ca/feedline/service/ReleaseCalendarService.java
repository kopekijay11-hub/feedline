package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;

/**
 * Server-side view of {@code static/release-calendar.json}: the official
 * sources whose release cadence is tracked. The polling cadence uses it to
 * keep those officials on the trading interval.
 */
@Service
public class ReleaseCalendarService {

    private static final Logger log = LoggerFactory.getLogger(ReleaseCalendarService.class);
    private static final String RESOURCE = "static/release-calendar.json";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Set<String> officialSources = Set.of();

    public ReleaseCalendarService() {
    }

    public boolean contains(String sourceName) {
        return sourceName != null && officialSources.contains(sourceName);
    }

    public Set<String> officialSources() {
        return Set.copyOf(officialSources);
    }

    @PostConstruct
    void init() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            load(is);
        } catch (IOException e) {
            log.warn("Failed to close {}: {}", RESOURCE, e.toString());
        }
    }

    void load(InputStream is) {
        if (is == null) {
            log.warn("Release calendar resource {} not found; treating no source as official", RESOURCE);
            officialSources = Set.of();
            return;
        }
        try {
            Map<String, Object> loaded = objectMapper.readValue(is, new TypeReference<>() {});
            officialSources = loaded == null ? Set.of() : Set.copyOf(loaded.keySet());
        } catch (IOException e) {
            log.warn("Release calendar resource {} unreadable ({}); treating no source as official",
                    RESOURCE, e.toString());
            officialSources = Set.of();
        }
    }
}
