package ca.feedline;

import ca.feedline.config.FeedProperties.Source;
import ca.feedline.health.ScorecardDeductionRule;
import ca.feedline.health.SourceHealthDetail;
import ca.feedline.health.SourceHealthService;
import ca.feedline.health.SourceScorecard;
import ca.feedline.health.SourceScorecardCalculator;
import ca.feedline.repository.FeedFetchWindowRepository;
import ca.feedline.repository.FeedSourceRepository;
import ca.feedline.repository.ItemRepository;
import ca.feedline.service.FeedPollerService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = "feed.scheduling-enabled=false")
class FeedFetchWindowIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.16-alpine")
            .withDatabaseName("feedline")
            .withUsername("feedline")
            .withPassword("feedline");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("feed.poll-delay", () -> "86400000");
        registry.add("feed.ssrf-allow-loopback", () -> "true");
    }

    @Autowired
    private FeedPollerService poller;

    @Autowired
    private SourceHealthService health;

    @Autowired
    private FeedSourceRepository sources;

    @Autowired
    private ItemRepository items;

    @Autowired
    private FeedFetchWindowRepository fetchWindows;

    private HttpServer server;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        items.deleteAll();
        fetchWindows.deleteAll();
        sources.deleteAll();
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        items.deleteAll();
        fetchWindows.deleteAll();
        sources.deleteAll();
    }

    @Test
    void keyholeSourceWithArrivalsFiresSparseWindow() {
        serve("/feed", rssFeed(2));

        Source source = new Source("Keyhole", "http://localhost:" + port + "/feed");
        source.setEnabled(true);
        int saved = poller.pollSingleSource(source);
        assertThat(saved).isEqualTo(2);

        SourceHealthDetail detail = health.healthFor(
                sources.findByUrl("http://localhost:" + port + "/feed").orElseThrow());
        assertThat(detail.maxFetchWindowSize7d()).isEqualTo(2);
        assertThat(detail.newItemInTrailing7d()).isTrue();
        assertThat(detail.lowFrequencyOfficial()).isFalse();

        SourceScorecard scorecard = SourceScorecardCalculator.score(detail);
        assertThat(scorecard.deductions())
                .anyMatch(d -> d.rule() == ScorecardDeductionRule.SPARSE_WINDOW && d.points() == 15);
    }

    @Test
    void healthySourceWithLargeWindowDoesNotFireSparseWindow() {
        serve("/feed", rssFeed(25));

        Source source = new Source("Healthy", "http://localhost:" + port + "/feed");
        source.setEnabled(true);
        int saved = poller.pollSingleSource(source);
        assertThat(saved).isEqualTo(25);

        SourceHealthDetail detail = health.healthFor(
                sources.findByUrl("http://localhost:" + port + "/feed").orElseThrow());
        assertThat(detail.maxFetchWindowSize7d()).isEqualTo(25);
        assertThat(detail.newItemInTrailing7d()).isTrue();

        SourceScorecard scorecard = SourceScorecardCalculator.score(detail);
        assertThat(scorecard.deductions())
                .noneMatch(d -> d.rule() == ScorecardDeductionRule.SPARSE_WINDOW);
    }

    private void serve(String path, String body) {
        server.createContext(path, new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/rss+xml; charset=utf-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });
    }

    private static String rssFeed(int itemCount) {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<rss version=\"2.0\"><channel><title>Fixture</title>")
                .append("<link>http://example.test</link><description>Fixture</description>");
        for (int i = 1; i <= itemCount; i++) {
            xml.append("<item><guid>guid-").append(i).append("</guid>")
                    .append("<link>http://example.test/").append(i).append("</link>")
                    .append("<title>Item ").append(i).append("</title>")
                    .append("<description>Item ").append(i).append("</description></item>");
        }
        xml.append("</channel></rss>");
        return xml.toString();
    }
}
