package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the PWA static assets (manifest, service worker, icons) are served with the
 * correct content types and that the entry page references them. Web (mock) environment only:
 * no backend API calls, no database, no containers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=none",
    "feed.scheduling-enabled=false",
    "feed.outbox.enabled=false"
})
class PwaStaticAssetsTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void manifestServedWithJsonContentTypeAndFeedlineName() throws Exception {
        String body = mockMvc.perform(get("/manifest.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"name\": \"Feedline\"");
        assertThat(body).contains("\"short_name\": \"Feedline\"");
        assertThat(body).contains("\"display\": \"standalone\"");
        assertThat(body).contains("\"theme_color\": \"#0b1117\"");
    }

    @Test
    void serviceWorkerServedWithJavaScriptContentType() throws Exception {
        String body = mockMvc.perform(get("/sw.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/javascript"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("/api/");
        assertThat(body).contains("x-offline");
        assertThat(body).contains("offline");
    }

    @Test
    void icon192ServedWithPngContentType() throws Exception {
        mockMvc.perform(get("/icon-192.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));
    }

    @Test
    void icon512ServedWithPngContentType() throws Exception {
        mockMvc.perform(get("/icon-512.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/png"));
    }

    @Test
    void entryPageReferencesManifestServiceWorkerAndThemeColor() throws Exception {
        String body = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("rel=\"manifest\"");
        assertThat(body).contains("href=\"/manifest.json\"");
        assertThat(body).contains("name=\"theme-color\"");
        assertThat(body).contains("content=\"#0b1117\"");
        assertThat(body).contains("/sw.js");
        assertThat(body).contains("/ops.css");
        assertThat(body).contains("/ops.js");
    }
}
