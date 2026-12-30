package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class OpsDashboardSeamTest {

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
        registry.add("feed.scheduling-enabled", () -> "false");
        registry.add("feed.outbox.enabled", () -> "false");
        registry.add("feed.admin.api-key", () -> "test-admin-token");
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rootServesDashboardHtmlWithoutAdminToken() throws Exception {
        String body = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("<title>Feedline Ops Dashboard</title>");
        assertThat(body).contains("id=\"view-reader\"");
        assertThat(body).contains("id=\"view-ops\"");
        assertThat(body).contains("id=\"status-strip\"");
        assertThat(body).contains("id=\"subscribe-popover\"");
        assertThat(body).contains("id=\"view-reader-btn\"");
        assertThat(body).contains("id=\"view-ops-btn\"");
        assertThat(body).contains("System &amp; Outbox Health");
        assertThat(body).contains("Feed Sources");
        assertThat(body).contains("Point-in-Time Items");
        assertThat(body).contains("Outbox Controls");
        assertThat(body).contains("/ops.js");

        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
    }

    @Test
    void staticAssetsArePublic() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"));

        String css = mockMvc.perform(get("/ops.css"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andReturn().getResponse().getContentAsString();
        assertThat(css).contains(".panel");

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentType()).containsAnyOf("javascript", "text/plain"))
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("/api/v1/sources/health");
        assertThat(js).contains("X-Admin-Token");
        assertThat(js).doesNotContain("feedline-admin-dev" + "-token");
    }

    @Test
    void viewSwitchingAssetsPresent() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/view.js");

        String viewJs = mockMvc.perform(get("/view.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(viewJs).contains("feedline.view");
    }

    @Test
    void opsJsAddsSortTopWhenQueryPresent() throws Exception {
        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(js).contains("function buildItemsQuery(cursor) {");
        assertThat(js).contains("const q = ui.filterQ.value.trim();");
        assertThat(js).contains("if (q) params.set('q', q);");
        assertThat(js).contains("if (q || state.topStories) params.set('sort', 'top');");
    }

    @Test
    void topStoriesToggleSendsSortTopWithoutQuery() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("id=\"top-stories\"");
        assertThat(html).contains(">Top stories</button>");

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("topStories: false");
        assertThat(js).contains("topStories: el('top-stories')");
        assertThat(js).contains("state.topStories = !state.topStories;");
        assertThat(js).contains("if (q || state.topStories) params.set('sort', 'top');");
    }

    @Test
    void importanceAssetsPresentAndMostPublishedAbsent() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).doesNotContain("Most published");
        assertThat(html).doesNotContain("data-panel=\"published\"");
        assertThat(html).doesNotContain("id=\"published-body\"");
        assertThat(html).doesNotContain("clusters?sinceHours=48&amp;sort=published");
        assertThat(html).doesNotContain("clusters?sinceHours=48&sort=published");
        assertThat(html).contains("data-sort=\"importanceScore\"");
        assertThat(html).contains("Top stories — same story, many sources");

        int topStoriesPanel = html.indexOf("data-panel=\"clusters\"");
        int sportsPanel = html.indexOf("data-panel=\"sports\"");
        int jobsPanel = html.indexOf("data-panel=\"jobs\"");
        int importancePanel = html.indexOf("data-panel=\"importance\"");
        int explorerPanel = html.indexOf("data-panel=\"items\"");
        int officialsPanel = html.indexOf("data-panel=\"officials\"");
        int subscribePanel = html.indexOf("data-panel=\"subscribe\"");
        assertThat(topStoriesPanel).isGreaterThanOrEqualTo(0);
        // Top Stories first, Sports directly under it, Jobs directly under Sports,
        // then importance, Explorer moved down directly above Official Releases.
        assertThat(sportsPanel).isGreaterThan(topStoriesPanel);
        assertThat(jobsPanel).isGreaterThan(sportsPanel);
        assertThat(importancePanel).isGreaterThan(jobsPanel);
        assertThat(explorerPanel).isGreaterThan(importancePanel);
        assertThat(officialsPanel).isGreaterThan(explorerPanel);
        assertThat(subscribePanel).isGreaterThan(officialsPanel);

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).doesNotContain("sort=published");
        assertThat(js).doesNotContain("loadPublished");
        assertThat(js).contains("importanceScore");
        assertThat(js).contains("/api/v1/clusters?sinceHours=48&sort=recent");
        assertThat(js).contains("/api/v1/clusters?sinceHours=48&sort=importance");
        int importanceLoader = js.indexOf("async function loadImportance");
        assertThat(importanceLoader).isGreaterThanOrEqualTo(0);
        assertThat(js.indexOf("sort=recent")).isLessThan(importanceLoader);
        assertThat(js.substring(importanceLoader, js.indexOf("function applyDensity")))
                .contains("importanceScore");
    }

    @Test
    void jobsPanelIsBeforeExplorerBeforeOfficials() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int jobsPanel = html.indexOf("data-panel=\"jobs\"");
        int explorerPanel = html.indexOf("data-panel=\"items\"");
        int officialsPanel = html.indexOf("data-panel=\"officials\"");
        assertThat(jobsPanel).isLessThan(explorerPanel);
        assertThat(explorerPanel).isLessThan(officialsPanel);

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("async function loadJobs");
        assertThat(js).contains("params.set('category', 'Jobs')");
        assertThat(js).contains("params.set('sort', 'recent')");
    }

    @Test
    void sportsPanelIsBetweenTopStoriesAndJobs() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int topStoriesPanel = html.indexOf("data-panel=\"clusters\"");
        int sportsPanel = html.indexOf("data-panel=\"sports\"");
        int jobsPanel = html.indexOf("data-panel=\"jobs\"");
        int officialsPanel = html.indexOf("data-panel=\"officials\"");
        assertThat(sportsPanel).isGreaterThan(topStoriesPanel);
        assertThat(jobsPanel).isGreaterThan(sportsPanel);
        assertThat(officialsPanel).isGreaterThan(jobsPanel);
        assertThat(html).contains("id=\"sports-chips\"");
        assertThat(html).contains("id=\"sports-q\"");
        assertThat(html).contains("id=\"sports-form\"");
        assertThat(html).contains("Latest sports");
        assertThat(html).contains("/feed/sports.xml");
        assertThat(html).contains("data-feed=\"/feed/sports.xml\"");

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("async function loadSports");
        assertThat(js).contains("function buildSportsQuery()");
        assertThat(js).contains("renderSportsChips()");
        assertThat(js).contains("const SPORTS_LEAGUES = ['All', 'NHL', 'NBA', 'NFL', 'MLB', 'Golf', 'Soccer']");
        assertThat(js).contains("state.selectedSportsLeague");
        assertThat(js).contains("params.set('sources', ids.join(','))");
        assertThat(js).contains("function allSportsSourceIds()");
        assertThat(js).contains("if (q) {");
        assertThat(js).contains("params.set('q', q);");
        assertThat(js).contains("loadSports(true).catch");
        assertThat(js).contains("loadSports(false).catch");
    }

    @Test
    void subscribePopoverAssetsPresent() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/subscribe.js");
        assertThat(html).contains("id=\"subscribe-popover\"");
        assertThat(html).contains("data-feed=\"/feed/trading.xml\"");
        assertThat(html).doesNotContain("business-markets");

        String js = mockMvc.perform(get("/subscribe.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("feedly.com/i/subscription/feed/");
        assertThat(js).contains("isPublicOrigin");
        assertThat(js).contains("cannot reach this local address");
    }

    @Test
    void adminEndpointsRemainProtected() throws Exception {
        mockMvc.perform(get("/api/v1/admin/outbox/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        mockMvc.perform(get("/api/v1/admin/outbox/poisoned"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        mockMvc.perform(get("/api/v1/admin/outbox/stats").header("X-Admin-Token", "test-admin-token"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }
    @Test
    void categoryChipsAndExplorerWindowUpdated() throws Exception {
        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(js).contains("const CATEGORY_ORDER = ['All', 'World', 'Trading'");
        assertThat(js).doesNotContain("Business & Markets");
        assertThat(js).contains("now.getTime() - 7 * 24 * 60 * 60 * 1000");
    }

    @Test
    void statusStripAssetsPresent() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("/status.js");
        assertThat(html).contains("id=\"status-strip\"");

        String statusJs = mockMvc.perform(get("/status.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(statusJs).contains("fl-health");
        assertThat(statusJs).contains("fl-outbox");
        assertThat(statusJs).contains("status-strip");
        assertThat(statusJs).contains("ops-alert-count");

        String opsJs = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(opsJs).contains("CustomEvent('fl-health'");
        assertThat(opsJs).contains("CustomEvent('fl-outbox'");

        String css = mockMvc.perform(get("/ops.css"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(css).contains(".status-strip");
        assertThat(css).doesNotContain(".ss-tile");
    }

    @Test
    void officialsLaneAssetsPresent() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("data-panel=\"officials\"");
        assertThat(html).contains("id=\"officials-body\"");
        assertThat(html).contains("/officials.js");

        String calendar = mockMvc.perform(get("/release-calendar.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andReturn().getResponse().getContentAsString();
        assertThat(calendar).contains("Federal Reserve Press Releases");
        assertThat(calendar).contains("RBA Media Releases");
        assertThat(calendar).contains("intervalDays");

        String officialsJs = mockMvc.perform(get("/officials.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(officialsJs).contains("officials-body");
        assertThat(officialsJs).contains("/release-calendar.json");
        assertThat(officialsJs).contains("/api/v1/sources/health");

        String css = mockMvc.perform(get("/ops.css"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(css).contains(".officials-grid");
        assertThat(css).contains(".official-card");
    }

    @Test
    void explorerSearchIgnoresWindowButRanksMatches() throws Exception {
        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("if (from && !q) params.set('fetchedFrom', from);");
        assertThat(js).contains("if (to && !q) params.set('fetchedTo', to);");
        assertThat(js).contains("if (q || state.topStories) params.set('sort', 'top');");
    }

    @Test
    void dashboardTimesUseEastern() throws Exception {
        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(js).contains("America/Toronto");
        assertThat(js).doesNotContain("replace('Z', ' UTC')");
    }

    @Test
    void opsJsDeclaresFunctionsAtTopLevel() throws Exception {
        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int loadJobs = js.indexOf("async function loadJobs");
        int loadSports = js.indexOf("async function loadSports");
        int leagueOfSource = js.indexOf("function leagueOfSource");
        int loadClusters = js.indexOf("async function loadClusters");

        assertThat(loadJobs).as("loadJobs present").isGreaterThanOrEqualTo(0);
        assertThat(loadSports).as("loadSports present").isGreaterThan(loadJobs);
        assertThat(leagueOfSource).as("sports helpers after loadJobs block").isGreaterThan(loadJobs);
        assertThat(loadClusters).as("loadClusters follows sports helpers").isGreaterThan(loadSports);
        assertThat(js.substring(loadJobs, leagueOfSource)).doesNotContain("async function loadSports");
    }

    @Test
    void jobsPanelHasFilterChipsMappedHonestlyToAdmittedSources() throws Exception {
        String html = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int jobsPanel = html.indexOf("data-panel=\"jobs\"");
        int chips = html.indexOf("id=\"jobs-chips\"");
        assertThat(jobsPanel).isGreaterThanOrEqualTo(0);
        assertThat(chips).isGreaterThan(jobsPanel);
        assertThat(html).contains("aria-label=\"Job filters\"");

        String js = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(js).contains("JOB_FILTERS = ['All', 'Ottawa', 'Software', 'Remote']");
        assertThat(js).contains("'Canada Job Bank Ottawa': 'Ottawa'");
        assertThat(js).contains("'Canada Job Bank Software': 'Software'");
        assertThat(js).contains("'We Work Remotely': 'Remote'");
        assertThat(js).contains("'Himalaya': 'Remote'");
        assertThat(js).contains("'Canada Job Bank Remote': 'Remote'");
        assertThat(js).contains("'Canada Job Bank Ottawa Remote': 'Remote'");
        assertThat(js).contains("selectedJobFilter: 'All'");
        assertThat(js).contains("function renderJobsChips()");
        assertThat(js).contains("function jobSourceIdsForFilter(filter)");
    }
}
