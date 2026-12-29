package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=none",
    "feed.scheduling-enabled=false",
    "feed.outbox.enabled=false"
})
class DashboardUxSeamTest {

    @Autowired
    private MockMvc mockMvc;

    private String html() throws Exception {
        MvcResult result = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn();
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private String js() throws Exception {
        MvcResult result = mockMvc.perform(get("/ops.js"))
                .andExpect(status().isOk())
                .andReturn();
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private String css() throws Exception {
        MvcResult result = mockMvc.perform(get("/ops.css"))
                .andExpect(status().isOk())
                .andReturn();
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void topBarIsSlimWithGlobalSearchHealthDotAndViewToggle() throws Exception {
        String html = html();
        assertThat(html).contains("<header class=\"topbar\" id=\"topbar\">");
        assertThat(html).contains("id=\"global-search\"");
        assertThat(html).contains("placeholder=\"Search news, jobs, sports\u2026\"");
        assertThat(html).contains("id=\"topbar-health\"");
        assertThat(html).contains("data-state=\"checking\"");
        assertThat(html).contains("id=\"view-reader-btn\"");
        assertThat(html).contains("id=\"view-ops-btn\"");
        int topbar = html.indexOf("<header");
        int adminKey = html.indexOf("id=\"admin-key\"");
        assertThat(adminKey).isGreaterThan(topbar);
        assertThat(html).doesNotContain("Operations dashboard");
        assertThat(html).doesNotContain("id=\"overall-status\"");
    }

    @Test
    void topBarComesFirstReaderPanelsStayInOrderOpsControlsComeLast() throws Exception {
        String html = html();
        int topbar = html.indexOf("<header");
        int statusStrip = html.indexOf("id=\"status-strip\"");
        int reader = html.indexOf("id=\"view-reader\"");
        int clusters = html.indexOf("data-panel=\"clusters\"");
        int items = html.indexOf("data-panel=\"items\"");
        int jobs = html.indexOf("data-panel=\"jobs\"");
        int sports = html.indexOf("data-panel=\"sports\"");
        int officials = html.indexOf("data-panel=\"officials\"");
        int importance = html.indexOf("data-panel=\"importance\"");
        int published = html.indexOf("data-panel=\"published\"");
        int subscribe = html.indexOf("data-panel=\"subscribe\"");
        int adminPanel = html.indexOf("data-panel=\"admin\"");
        int opsControls = html.indexOf("id=\"ops-controls\"");
        assertThat(topbar).isLessThan(statusStrip);
        assertThat(statusStrip).isLessThan(reader);
        assertThat(clusters).isLessThan(items);
        assertThat(items).isLessThan(jobs);
        assertThat(jobs).isLessThan(sports);
        assertThat(sports).isLessThan(officials);
        assertThat(officials).isLessThan(importance);
        assertThat(importance).isLessThan(published);
        assertThat(published).isLessThan(subscribe);
        assertThat(opsControls).isGreaterThan(subscribe);
        assertThat(opsControls).isGreaterThan(adminPanel);
    }

    @Test
    void globalSearchBoxAndResultsViewPresent() throws Exception {
        String html = html();
        assertThat(html).contains("id=\"global-search\"");
        assertThat(html).contains("id=\"global-search-clear\"");
        assertThat(html).contains("id=\"search-results\"");
        assertThat(html).contains("id=\"search-results-body\"");
        assertThat(html).contains("id=\"search-count\"");
        assertThat(html).contains("id=\"search-clear\"");
    }

    @Test
    void globalSearchWiringReachesItemsApiWithCategoryLabels() throws Exception {
        String js = js();
        assertThat(js).contains("async function runGlobalSearch(query)");
        assertThat(js).contains("params.set('q', query);");
        assertThat(js).contains("params.set('size', '100');");
        assertThat(js).contains("'/api/v1/items?' + params.toString()");
        assertThat(js).contains("function globalSearchCategoryOf(item)");
        assertThat(js).contains("if (cat === 'Jobs') return 'Jobs';");
        assertThat(js).contains("if (cat === 'Sports') return 'Sports';");
        assertThat(js).contains("return 'News';");
        assertThat(js).contains("function renderSearchResults(items, total, query)");
        assertThat(js).contains("search-cat-${cat}");
        assertThat(js).contains("function setSearchViewVisible(show)");
        assertThat(js).contains("function clearGlobalSearch()");
        assertThat(js).contains("function initGlobalSearch()");
    }

    @Test
    void topBarHealthDotDrivenByFlHealthEvents() throws Exception {
        String js = js();
        assertThat(js).contains("window.addEventListener('fl-health', renderTopBarHealth)");
        assertThat(js).contains("function topBarHealthState()");
        assertThat(js).contains("function renderTopBarHealth()");
        assertThat(js).contains("return 'checking'");
        assertThat(js).contains("return 'degraded'");
        assertThat(js).contains("return 'down'");
        assertThat(js).contains("return 'up'");
        String css = css();
        assertThat(css).contains(".health-dot[data-state=\"up\"]");
        assertThat(css).contains(".health-dot[data-state=\"degraded\"]");
        assertThat(css).contains(".health-dot[data-state=\"down\"]");
        assertThat(css).contains(".health-dot[data-state=\"checking\"]");
        assertThat(css).contains("position: sticky");
    }

    @Test
    void opsControlsAreAtBottomWithHandlersIntact() throws Exception {
        String html = html();
        for (String id : new String[] {"admin-key", "save-key", "clear-key", "auto-refresh", "refresh-all", "pause-btn", "mute-btn", "density-btn", "streams-btn"}) {
            assertThat(html).contains("id=\"" + id + "\"");
        }
        int opsControls = html.indexOf("id=\"ops-controls\"");
        int subscribePanel = html.indexOf("data-panel=\"subscribe\"");
        int adminPanel = html.indexOf("data-panel=\"admin\"");
        assertThat(opsControls).isGreaterThan(subscribePanel);
        assertThat(opsControls).isGreaterThan(adminPanel);
        String js = js();
        assertThat(js).contains("ui.saveKey.addEventListener('click'");
        assertThat(js).contains("ui.autoRefresh.addEventListener('change'");
        assertThat(js).contains("ui.refreshAll.addEventListener('click'");
        assertThat(js).contains("ui.pauseBtn.addEventListener('click'");
        assertThat(js).contains("ui.muteBtn.addEventListener('click'");
        assertThat(js).contains("ui.densityBtn.addEventListener('click'");
        assertThat(js).contains("ui.streamsBtn.addEventListener('click'");
    }

    @Test
    void servedOpsJsPassesNodeCheck() throws Exception {
        String body = js();
        Path tmp = Files.createTempFile("ops", ".js");
        try {
            Files.writeString(tmp, body);
            ProcessBuilder pb = new ProcessBuilder("node", "--check", tmp.toString());
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("ops.js must be syntactically valid (node --check). Output:%n%s", output)
                    .isZero();
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
