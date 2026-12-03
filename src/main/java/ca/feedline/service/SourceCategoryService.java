package ca.feedline.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

@Service
public class SourceCategoryService {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Map<String, String> categories = Map.of();

    public SourceCategoryService() {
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
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("static/categories.json")) {
            if (is == null) {
                categories = Map.of();
                return;
            }
            Map<String, String> loaded = objectMapper.readValue(is, new TypeReference<>() {});
            categories = loaded == null ? Map.of() : Map.copyOf(loaded);
        } catch (IOException e) {
            categories = Map.of();
        }
    }
}
