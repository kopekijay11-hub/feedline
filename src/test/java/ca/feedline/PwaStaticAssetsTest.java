package ca.feedline;

import ca.feedline.config.FeedProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the PWA static assets (manifest, service worker, icons) are served with the
 * correct content types and that the entry page references them. WebMvc slice only:
 * no backend API calls, no database, no containers.
 */
@WebMvcTest(controllers = PwaStaticAssetsTest.NoopController.class)
@Import(PwaStaticAssetsTest.Config.class)
class PwaStaticAssetsTest {

    @RestController
    static class NoopController {
    }

    @TestConfiguration
    static class Config {
        @Bean
        FeedProperties feedProperties() {
            return new FeedProperties();
        }
    }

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
        assertThat(body).contains("const CACHE_NAME = 'feedline-app-shell-");
        assertThat(body).doesNotContain("@maven.build.timestamp@");
        assertThat(body).contains("skipWaiting()");
        assertThat(body).contains("clients.claim()");
        assertThat(body).contains("caches.delete(");
        assertThat(body).contains("isHtmlOrNavigation");
        assertThat(body).contains("/api/");
        assertThat(body).contains("x-offline");
        assertThat(body).contains("offline");
    }

    @Test
    void serviceWorkerJsIsSyntacticallyValid() throws Exception {
        String body = mockMvc.perform(get("/sw.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertJsSyntacticallyValid("sw", body);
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
        assertThat(body).contains("updateViaCache: 'none'");
        assertThat(body).contains("reg.update()");
        assertThat(body).contains("/ops.css");
        assertThat(body).contains("/ops.js");
    }

    @Test
    void opsJsIsSyntacticallyValid() throws Exception {
        String body = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertJsSyntacticallyValid("ops", body);
    }

    private static void assertJsSyntacticallyValid(String prefix, String body) throws Exception {
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile(prefix, ".js");
        try {
            java.nio.file.Files.writeString(tmp, body);
            ProcessBuilder pb = new ProcessBuilder("node", "--check", tmp.toString());
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("%s.js must be syntactically valid (node --check). Output:%n%s", prefix, output)
                    .isZero();
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
    }
}
