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

@Service
public class SourceCategoryService {

    private static final Logger log = LoggerFactory.getLogger(SourceCategoryService.class);
    private static final String RESOURCE = "static/categories.json";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Map<String, String> categories = Map.of();

    public SourceCategoryService() {
    }

    /**
     * Creates a service with the category map loaded from the classpath resource.
     * Used by non-Spring callers (for example the clustering service when built
     * directly in tests) so they do not depend on {@code @PostConstruct}.
     */
    public static SourceCategoryService loaded() {
        SourceCategoryService service = new SourceCategoryService();
        service.reload();
        return service;
    }

    /**
     * (Re)loads the source-to-category map from {@code static/categories.json}.
     */
    public void reload() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(RESOURCE)) {
            load(is);
        } catch (IOException e) {
            log.warn("Failed to close {}: {}", RESOURCE, e.toString());
        }
    }

    /**
     * Returns the category for a source name, or {@code null} when the source
     * is not mapped in {@code static/categories.json}.
     */
    public String categoryForSourceName(String sourceName) {
        if (sourceName == null) {
            return null;
        }
        return categories.get(sourceName);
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
            log.warn("Source category resource {} not found; falling back to an empty category map", RESOURCE);
            categories = Map.of();
            return;
        }
        try {
            Map<String, String> loaded = objectMapper.readValue(is, new TypeReference<>() {});
            categories = loaded == null ? Map.of() : Map.copyOf(loaded);
        } catch (IOException e) {
            log.warn("Source category resource {} unreadable ({}); falling back to an empty category map",
                    RESOURCE, e.toString());
            categories = Map.of();
        }
    }
}
