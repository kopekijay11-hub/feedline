package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardUxSeamTest {

    private String readStatic(String name) throws Exception {
        return new ClassPathResource("static/" + name).getContentAsString(StandardCharsets.UTF_8);
    }

    private String html() throws Exception {
        return readStatic("index.html");
    }

    private String js() throws Exception {
        return readStatic("ops.js");
    }

    private String css() throws Exception {
        return readStatic("ops.css");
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
        int sports = html.indexOf("data-panel=\"sports\"");
        int jobs = html.indexOf("data-panel=\"jobs\"");
        int weather = html.indexOf("data-panel=\"weather\"");
        int importance = html.indexOf("data-panel=\"importance\"");
        int items = html.indexOf("data-panel=\"items\"");
        int officials = html.indexOf("data-panel=\"officials\"");
        int subscribe = html.indexOf("data-panel=\"subscribe\"");
        int adminPanel = html.indexOf("data-panel=\"admin\"");
        int opsControls = html.indexOf("id=\"ops-controls\"");
        assertThat(html).doesNotContain("data-panel=\"published\"");
        assertThat(topbar).isLessThan(statusStrip);
        assertThat(statusStrip).isLessThan(reader);
        // Weather strip first under topbar/saved-searches/status-strip, then Top Stories,
        // Sports, Jobs, importance, Explorer, Official Releases, Subscribe.
        assertThat(weather).isLessThan(clusters);
        assertThat(clusters).isLessThan(sports);
        assertThat(sports).isLessThan(jobs);
        assertThat(jobs).isLessThan(importance);
        assertThat(importance).isLessThan(items);
        assertThat(items).isLessThan(officials);
        assertThat(officials).isLessThan(subscribe);
        assertThat(opsControls).isGreaterThan(subscribe);
        assertThat(opsControls).isGreaterThan(adminPanel);
    }

    @Test
    void weatherPanelReplacesOttawaNewsPanelInSameSlot() throws Exception {
        String html = html();
        assertThat(html).contains("data-panel=\"weather\"");
        assertThat(html).contains("id=\"weather-title\"");
        assertThat(html).contains("id=\"weather-body\"");
        assertThat(html).contains("id=\"weather-state\"");
        assertThat(html).contains("id=\"weather-updated\"");
        assertThat(html).contains("id=\"weather-error\"");
        assertThat(html).doesNotContain("id=\"ottawa-q\"");
        assertThat(html).doesNotContain("id=\"ottawa-body\"");

        // The Ottawa RSS feed itself is kept (only the dashboard panel was swapped).
        assertThat(html).contains("href=\"/feed/ottawa.xml\"");
        assertThat(html).contains("data-feed=\"/feed/ottawa.xml\"");

        String js = js();
        assertThat(js).contains("async function loadWeather");
        assertThat(js).contains("fetchJson('/api/v1/weather')");
        assertThat(js).contains("loadWeather(true).catch");
        assertThat(js).contains("loadWeather(false).catch");
        assertThat(js).doesNotContain("async function loadOttawa");
    }

    @Test
    void weatherPanelHasLocalNationalWorldTabsAndLocalStorageWithoutRadar() throws Exception {
        String html = html();
        assertThat(html).contains("data-weather-tab=\"local\"");
        assertThat(html).contains("data-weather-tab=\"national\"");
        assertThat(html).contains("data-weather-tab=\"world\"");
        assertThat(html).doesNotContain("radar");

        String js = js();
        assertThat(js).contains("feedline.weather.tab");
        assertThat(js).contains("feedline.weather.localArea");
        assertThat(js).contains("/api/v1/weather/tier?tier=");
        assertThat(js).doesNotContain("/api/v1/weather/radar");
        assertThat(js).doesNotContain("weather-radar");

        String css = css();
        assertThat(css).contains(".weather-tabs");
        assertThat(css).contains(".weather-grid");
        assertThat(css).doesNotContain(".weather-radar");
    }

    @Test
    void weatherCompactStripStructureAndResponsiveCss() throws Exception {
        String html = html();
        assertThat(html).contains("class=\"panel panel-wide weather-strip\"");
        assertThat(html).contains("class=\"weather-strip-head\"");
        assertThat(html).contains("id=\"weather-header-switcher\"");
        assertThat(html).contains("class=\"weather-strip-footer\"");
        assertThat(html).contains("id=\"weather-attribution\"");

        int weatherPanel = html.indexOf("data-panel=\"weather\"");
        int footer = html.indexOf("class=\"weather-strip-footer\"");
        int updated = html.indexOf("id=\"weather-updated\"");
        assertThat(footer).isGreaterThan(weatherPanel);
        assertThat(updated).isGreaterThan(footer);

        String js = js();
        assertThat(js).contains("weather-strip-row");
        assertThat(js).contains("weather-current");
        assertThat(js).contains("nextDays.slice(0, 3)");
        assertThat(js).contains("weather-city-select");
        assertThat(js).contains("weather-tier-detail");

        String css = css();
        assertThat(css).contains(".weather-strip {");
        assertThat(css).contains(".weather-strip-row {");
        assertThat(css).contains(".weather-current {");
        assertThat(css).contains(".weather-days {");
        assertThat(css).contains(".weather-strip-footer {");
        assertThat(css).contains("overflow-x: auto");
    }

    @Test
    void weatherStripRebalanceProportionsAndMobileWrapCss() throws Exception {
        String css = css();
        int currentIdx = css.indexOf(".weather-current {");
        int currentEnd = css.indexOf('}', currentIdx);
        String currentBlock = css.substring(currentIdx, currentEnd);
        assertThat(currentBlock).contains("flex: 2 1 0;");
        assertThat(currentBlock).contains("display: grid;");
        assertThat(currentBlock).contains("column-gap: 16px;");

        int daysIdx = css.indexOf(".weather-days {");
        int daysEnd = css.indexOf('}', daysIdx);
        String daysBlock = css.substring(daysIdx, daysEnd);
        assertThat(daysBlock).contains("flex: 3 1 0;");

        int dayIdx = css.indexOf(".weather-day {");
        int dayEnd = css.indexOf('}', dayIdx);
        String dayBlock = css.substring(dayIdx, dayEnd);
        assertThat(dayBlock).contains("flex: 1 1 0;");
        assertThat(dayBlock).contains("min-width: 84px;");

        assertThat(css).contains(".weather-temp { font-size: 34px;");
        assertThat(css).contains(".weather-feels-like { font-size: 13px;");
        assertThat(css).contains(".weather-day .weather-condition {");
        assertThat(css).contains("grid-template-columns: repeat(2, minmax(0, 1fr));");
        assertThat(css).contains("overflow-x: visible;");
        assertThat(css).contains(".weather-grid {");
        assertThat(css).contains(".weather-city-card {");
    }

    @Test
    void explorerSourcesBoxIsThemedNotWhiteBox() throws Exception {
        String css = css();
        assertThat(css).contains(".source-picker {");
        int pickerIdx = css.indexOf(".source-picker {");
        int pickerEnd = css.indexOf('}', pickerIdx);
        String pickerBlock = css.substring(pickerIdx, pickerEnd);
        assertThat(pickerBlock).contains("background: #0d1620");
        assertThat(pickerBlock).contains("color: var(--text)");
        assertThat(pickerBlock).contains("border: 1px solid var(--line-strong)");
        assertThat(pickerBlock).doesNotContain("#fff");
        assertThat(css).contains(".source-picker option:checked");
        int chipIdx = css.indexOf(".chip {");
        int chipEnd = css.indexOf('}', chipIdx);
        String chipBlock = css.substring(chipIdx, chipEnd);
        assertThat(chipBlock).contains("color: var(--text)");
        int activeIdx = css.indexOf(".chip.active {");
        int activeEnd = css.indexOf('}', activeIdx);
        String activeBlock = css.substring(activeIdx, activeEnd);
        assertThat(activeBlock).contains("background: var(--accent)");
        assertThat(activeBlock).contains("color: #071018");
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
