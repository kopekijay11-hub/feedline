package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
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

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Set<String> officialSources = Set.of();

    public ReleaseCalendarService() {
    }

    public boolean contains(String sourceName) {
        return sourceName != null && officialSources.contains(sourceName);
    }

    public Set<String> officialSources() {
        return officialSources;
    }

    @PostConstruct
    void init() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("static/release-calendar.json")) {
            if (is == null) {
                officialSources = Set.of();
                return;
            }
            Map<String, Object> loaded = objectMapper.readValue(is, new TypeReference<>() {});
            officialSources = loaded == null ? Set.of() : Set.copyOf(loaded.keySet());
        } catch (IOException e) {
            officialSources = Set.of();
        }
    }
}
