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

/**
 * Hermetic seam tests for the dashboard top cleanup (operator-approved
 * 2026-12-29): single slim top bar, one-line health strip, phone
 * breakpoint CSS, and served-JS syntax guard.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=none",
    "feed.scheduling-enabled=false",
    "feed.outbox.enabled=false"
})
class DashboardTopCleanupSeamTest {

    @Autowired
    private MockMvc mockMvc;

    private String html() throws Exception {
        MvcResult result = mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andReturn();
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private String js(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path))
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
    void topBarIsSingleSlimRowWithBrandSearchHealthDotAndViewToggle() throws Exception {
        String html = html();
        assertThat(html).contains("<header class=\"topbar\" id=\"topbar\">");
        assertThat(html).contains("class=\"brand-mark\"");
        assertThat(html).contains("<h1>Feedline</h1>");
        assertThat(html).contains("id=\"global-search\"");
        assertThat(html).contains("id=\"topbar-health\"");
        assertThat(html).contains("id=\"view-reader-btn\"");
        assertThat(html).contains("id=\"view-ops-btn\"");
        assertThat(html).doesNotContain("Operations dashboard");
        assertThat(html).doesNotContain("id=\"overall-status\"");
        assertThat(html).doesNotContain("ss-tile");
        int topbar = html.indexOf("<header");
        int statusStrip = html.indexOf("id=\"status-strip\"");
        int reader = html.indexOf("id=\"view-reader\"");
        assertThat(statusStrip).isGreaterThan(topbar);
        assertThat(reader).isGreaterThan(statusStrip);
    }

    @Test
    void topBarHasNoCardLookAndStripIsOneLine() throws Exception {
        String css = css();
        assertThat(css).contains("position: sticky");
        assertThat(css).doesNotContain(".status-banner");
        assertThat(css).doesNotContain(".ss-tile");
        assertThat(css).doesNotContain(".status-main");
        assertThat(css).contains(".status-strip");
    }

    @Test
    void phoneBreakpointKeepsTopBarSingleRow() throws Exception {
        String css = css();
        assertThat(css).contains("@media (max-width: 700px)");
        int phoneIdx = css.indexOf("@media (max-width: 700px)");
        String phoneBlock = css.substring(phoneIdx);
        assertThat(phoneBlock).contains("flex-wrap: nowrap");
        assertThat(phoneBlock).contains(".topbar-search { flex: 1 1 0;");
        assertThat(css).doesNotContain(".topbar { flex-direction: column");
    }

    @Test
    void healthStripRendersUpDegradedDownAndOutboxConditional() throws Exception {
        String statusJs = js("/status.js");
        String content = STUBS + "\n" + statusJs + "\n" + CHECKS;
        Path tmp = Files.createTempFile("statusstrip", ".js");
        try {
            Files.writeString(tmp, content);
            Process proc = new ProcessBuilder("node", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String error = new String(proc.getErrorStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("status.js strip harness output:%n%s%s", output, error)
                    .isZero();
            assertThat(output).contains("STRIP_OK");
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Test
    void servedJsPassesNodeCheck() throws Exception {
        for (String path : new String[] {"/ops.js", "/status.js", "/view.js", "/subscribe.js", "/officials.js"}) {
            String body = js(path);
            Path tmp = Files.createTempFile("js", ".js");
            try {
                Files.writeString(tmp, body);
                Process proc = new ProcessBuilder("node", "--check", tmp.toString()).start();
                String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                int exit = proc.waitFor();
                assertThat(exit)
                        .as("%s must be syntactically valid (node --check). Output:%n%s", path, output)
                        .isZero();
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    private static final String STUBS = """
var __listeners = {};
var __els = {};
function __mkEl() {
  return {
    _text: '',
    _attrs: {},
    set textContent(v) { this._text = String(v); },
    get textContent() { return this._text; },
    setAttribute: function (k, v) { this._attrs[k] = String(v); },
    getAttribute: function (k) { return (k in this._attrs) ? this._attrs[k] : null; },
    removeAttribute: function (k) { delete this._attrs[k]; }
  };
}
var __strip = __mkEl();
__els['status-strip'] = __strip;
var document = {
  readyState: 'complete',
  getElementById: function (id) { return __els[id] || null; },
  addEventListener: function () {},
  createElement: function () { return __mkEl(); },
  body: { classList: { contains: function () { return false; } } }
};
var window = {
  addEventListener: function (type, fn) { __listeners[type] = fn; },
  setInterval: function () { return 0; },
  dispatchEvent: function () {}
};
""";

    private static final String CHECKS = """
var nowIso = new Date(Date.now() - 52000).toISOString();
function assertLine(expected) {
  if (__strip.textContent !== expected) {
    console.error('MISMATCH');
    console.error('expected: ' + expected);
    console.error('actual:   ' + __strip.textContent);
    process.exit(1);
  }
}
if (__strip.textContent !== 'Checking service health\\u2026') {
  console.error('initial line mismatch: ' + __strip.textContent);
  process.exit(1);
}
__listeners['fl-health']({ detail: { actuatorOk: true, total: 60, up: 60, needing: 0, heartbeatStale: false, lastCompletedPollCycle: nowIso } });
assertLine('\\u25CF All sources healthy \\u00B7 60/60 up \\u00B7 last poll 52s ago \\u00B7 SYSTEM UP');
if (__strip.getAttribute('data-state') !== 'ok') { console.error('data-state ok missing'); process.exit(1); }
__listeners['fl-health']({ detail: { actuatorOk: true, total: 60, up: 57, needing: 3, heartbeatStale: false, lastCompletedPollCycle: nowIso } });
assertLine('\\u25CF 3 of 60 sources need attention \\u00B7 57/60 up \\u00B7 last poll 52s ago \\u00B7 SYSTEM UP');
if (__strip.getAttribute('data-state') !== 'degraded') { console.error('data-state degraded missing'); process.exit(1); }
__listeners['fl-health']({ detail: { actuatorOk: false, total: null, up: null, needing: null, heartbeatStale: false, lastCompletedPollCycle: null } });
assertLine('\\u25CF Service health down \\u00B7 last poll \\u2014 \\u00B7 SYSTEM DOWN');
if (__strip.getAttribute('data-state') !== 'down') { console.error('data-state down missing'); process.exit(1); }
__listeners['fl-health']({ detail: { actuatorOk: true, total: 60, up: 60, needing: 0, heartbeatStale: false, lastCompletedPollCycle: nowIso } });
__listeners['fl-outbox']({ detail: { pendingCount: 2, publishedCount: 5, poisonedCount: 1 } });
assertLine('\\u25CF All sources healthy \\u00B7 60/60 up \\u00B7 last poll 52s ago \\u00B7 SYSTEM UP \\u00B7 Outbox waiting: 2 \\u00B7 Outbox poisoned: 1');
__listeners['fl-outbox']({ detail: { pendingCount: 0, publishedCount: 5, poisonedCount: 0 } });
assertLine('\\u25CF All sources healthy \\u00B7 60/60 up \\u00B7 last poll 52s ago \\u00B7 SYSTEM UP');
console.log('STRIP_OK');
""";
}
