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
 * Hermetic seam tests for saved searches + new-since-last-visit
 * (operator-approved 2026-12-29): DOM/CSS presence, save/remove/undo
 * + 200-ID cap, stubbed API badge states (new/seen/none/error/offline),
 * NEW highlight + mark-seen, and served-JS syntax guard.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.enabled=false",
    "spring.jpa.hibernate.ddl-auto=none",
    "feed.scheduling-enabled=false",
    "feed.outbox.enabled=false"
})
class SavedSearchesSeamTest {

    @Autowired
    private MockMvc mockMvc;

    private String getStatic(String path) throws Exception {
        MvcResult result = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn();
        return new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private String runNodeWithOpsJs(String setupScript, String testScript) throws Exception {
        String opsJs = getStatic("/ops.js");
        String content = NODE_HARNESS_PREFIX + "\n" + setupScript + "\n" + opsJs + "\n" + testScript;
        Path tmp = Files.createTempFile("saved-searches", ".js");
        try {
            Files.writeString(tmp, content);
            Process proc = new ProcessBuilder("node", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String error = new String(proc.getErrorStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("Node harness failed (exit %d):%nSTDOUT:%n%s%nSTDERR:%n%s", exit, output, error)
                    .isZero();
            return output;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    @Test
    void savedSearchesBarAndSaveButtonPresentUnderTopBar() throws Exception {
        String html = getStatic("/index.html");
        String css = getStatic("/ops.css");
        assertThat(html).contains("id=\"saved-searches-bar\"");
        assertThat(html).contains("id=\"saved-searches-chips\"");
        assertThat(html).contains("id=\"saved-searches-undo\"");
        assertThat(html).contains("id=\"save-search-btn\"");
        assertThat(html).contains(">Save this search</button>");
        int headerEnd = html.indexOf("</header>");
        int savedBar = html.indexOf("id=\"saved-searches-bar\"");
        int statusStrip = html.indexOf("id=\"status-strip\"");
        assertThat(savedBar).isGreaterThan(headerEnd);
        assertThat(savedBar).isLessThan(statusStrip);

        assertThat(css).contains(".saved-searches-bar");
        assertThat(css).contains(".saved-pin");
        assertThat(css).contains(".saved-pin-badge");
        assertThat(css).contains(".search-result-new");
        assertThat(css).contains(".search-new-badge");
    }

    @Test
    void saveRemoveUndoAndSeenIdsCapInLocalStorage() throws Exception {
        String script = """
            (async () => {
              await flushMicrotasks();
              const manyItems = [];
              for (let i = 1; i <= 205; i++) {
                manyItems.push({ id: i, sourceId: 1, title: 'Senators ' + i, fetchedAt: '2026-12-29T18:00:00Z' });
              }
              __setFetchHandler(async (url) => {
                if (url.startsWith('/api/v1/items')) {
                  return __jsonResp(200, { items: manyItems, total: 205, hasMore: true });
                }
                return __defaultResp(url);
              });
              const gs = document.getElementById('global-search');
              gs.value = 'Senators';
              await gs._fire('keydown', { key: 'Enter' });
              await flushMicrotasks();

              const errText = document.getElementById('search-error').textContent;
              assert(!errText, 'unexpected search error: ' + errText);
              assert(document.getElementById('search-results-body').innerHTML.includes('Senators 1'), 'search results should render');

              const saveBtn = document.getElementById('save-search-btn');
              assert(saveBtn.disabled === false, 'save button should be enabled');
              await saveBtn._fire('click');
              await flushMicrotasks();

              const stored = JSON.parse(localStorage.getItem('fl_saved_searches'));
              assert(stored.length === 1, 'should store 1 pin');
              assert(stored[0].query === 'Senators', 'query should match');
              assert(stored[0].seenIds.length === 200, 'seenIds must be capped at 200, got ' + stored[0].seenIds.length);
              assert(saveBtn.disabled === true && saveBtn.textContent === 'Saved', 'save button should show Saved');

              const chips = document.getElementById('saved-searches-chips').children;
              assert(chips.length === 1, 'should render 1 chip');
              const badge = chips[0].children[0].children[1];
              assert(badge.textContent === '0' && badge.dataset.state === 'zero', 'first save must be baseline 0, got ' + badge.textContent);

              // Remove pin via x button -> confirm-free undo
              const removeBtn = chips[0].children[1];
              await removeBtn._fire('click');
              assert(JSON.parse(localStorage.getItem('fl_saved_searches')).length === 0, 'pin should be removed immediately');
              const undoEl = document.getElementById('saved-searches-undo');
              assert(!undoEl.classList.contains('hidden'), 'undo banner should be visible');
              const undoBtn = undoEl.children[1];
              await undoBtn._fire('click');
              await flushMicrotasks();
              assert(JSON.parse(localStorage.getItem('fl_saved_searches')).length === 1, 'undo should restore pin');
              console.log('SAVE_REMOVE_UNDO_OK');
            })();
            """;
        String out = runNodeWithOpsJs("", script);
        assertThat(out).contains("SAVE_REMOVE_UNDO_OK");
    }

    @Test
    void badgeCountLogicHandlesNewSeenNoneErrorAndOffline() throws Exception {
        String setup = """
            localStorage.setItem('fl_saved_searches', JSON.stringify([
              { id: 'p_new', query: 'Senators', label: 'Senators', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [10] },
              { id: 'p_seen', query: 'Ottawa', label: 'Ottawa', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [20] },
              { id: 'p_none', query: 'Java', label: 'Java', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [30] },
              { id: 'p_err', query: 'Broken', label: 'Broken', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [40] },
              { id: 'p_off', query: 'OfflineQ', label: 'OfflineQ', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [50] }
            ]));
            __setFetchHandler(async (url) => {
              if (url.includes('q=Senators')) {
                return __jsonResp(200, { items: [
                  { id: 10, title: 'Old', fetchedAt: '2026-12-29T18:00:00Z' },
                  { id: 11, title: 'New 1', fetchedAt: '2026-12-29T18:05:00Z' },
                  { id: 12, title: 'New 2', fetchedAt: '2026-12-29T18:06:00Z' }
                ], total: 3 });
              }
              if (url.includes('q=Ottawa')) {
                return __jsonResp(200, { items: [{ id: 20, title: 'Already seen', fetchedAt: '2026-12-29T18:00:00Z' }], total: 1 });
              }
              if (url.includes('q=Java')) {
                return __jsonResp(200, { items: [], total: 0 });
              }
              if (url.includes('q=Broken')) {
                return __jsonResp(500, { title: 'Server Error', detail: 'boom' });
              }
              if (url.includes('q=OfflineQ')) {
                return { ok: false, status: 503, headers: { get: (k) => k.toLowerCase() === 'x-offline' ? 'true' : null }, text: async () => '{}' };
              }
              return __defaultResp(url);
            });
            """;
        String script = """
            (async () => {
              await flushMicrotasks();
              const chips = document.getElementById('saved-searches-chips').children;
              assert(chips.length === 5, 'expected 5 chips, got ' + chips.length);
              const byQuery = {};
              for (const c of chips) {
                const label = c.children[0].children[0].textContent;
                const badge = c.children[0].children[1];
                byQuery[label] = { text: badge.textContent, state: badge.dataset.state };
              }
              assert(byQuery['Senators'].text === '2' && byQuery['Senators'].state === 'new', 'Senators should be 2/new: ' + JSON.stringify(byQuery['Senators']));
              assert(byQuery['Ottawa'].text === '0' && byQuery['Ottawa'].state === 'zero', 'Ottawa should be 0/zero: ' + JSON.stringify(byQuery['Ottawa']));
              assert(byQuery['Java'].text === '0' && byQuery['Java'].state === 'zero', 'Java should be 0/zero: ' + JSON.stringify(byQuery['Java']));
              assert(byQuery['Broken'].text === "couldn't check" && byQuery['Broken'].state === 'error', 'Broken should be couldnt check/error: ' + JSON.stringify(byQuery['Broken']));
              assert(byQuery['OfflineQ'].text === 'offline' && byQuery['OfflineQ'].state === 'offline', 'OfflineQ should be offline: ' + JSON.stringify(byQuery['OfflineQ']));
              console.log('BADGE_STATES_OK');
            })();
            """;
        String out = runNodeWithOpsJs(setup, script);
        assertThat(out).contains("BADGE_STATES_OK");
    }

    @Test
    void openingPinHighlightsNewItemsAndMarksSeen() throws Exception {
        String setup = """
            localStorage.setItem('fl_saved_searches', JSON.stringify([
              { id: 'p_sen', query: 'Senators', label: 'Senators', lastSeenAt: '2026-12-29T18:00:00Z', seenIds: [101] }
            ]));
            __setFetchHandler(async (url) => {
              if (url.startsWith('/api/v1/items')) {
                return __jsonResp(200, { items: [
                  { id: 501, sourceId: 1, title: 'Senators win in OT', fetchedAt: '2026-12-29T18:10:00Z' },
                  { id: 101, sourceId: 1, title: 'Senators morning skate', fetchedAt: '2026-12-29T18:00:00Z' }
                ], total: 2 });
              }
              return __defaultResp(url);
            });
            """;
        String script = """
            (async () => {
              await flushMicrotasks();
              const chips = document.getElementById('saved-searches-chips').children;
              assert(chips[0].children[0].children[1].textContent === '1', 'badge should be 1 before click');
              await chips[0].children[0]._fire('click');
              await flushMicrotasks();

              const bodyHtml = document.getElementById('search-results-body').innerHTML;
              assert(bodyHtml.includes('search-result-new'), 'NEW item should have search-result-new class');
              assert(bodyHtml.includes('<span class="search-new-badge">NEW</span>'), 'NEW item should have NEW badge');
              const firstIdx = bodyHtml.indexOf('Senators win in OT');
              const newBadgeIdx = bodyHtml.indexOf('search-new-badge');
              assert(newBadgeIdx < firstIdx && bodyHtml.indexOf('search-new-badge', firstIdx) === -1, 'only new item 501 should be marked NEW');

              const updatedChips = document.getElementById('saved-searches-chips').children;
              assert(updatedChips[0].children[0].children[1].textContent === '0', 'badge should reset to 0 after opening');
              const stored = JSON.parse(localStorage.getItem('fl_saved_searches'));
              assert(stored[0].seenIds.includes(501) && stored[0].seenIds.includes(101), 'both ids should be in seenIds');
              console.log('HIGHLIGHT_AND_MARK_SEEN_OK');
            })();
            """;
        String out = runNodeWithOpsJs(setup, script);
        assertThat(out).contains("HIGHLIGHT_AND_MARK_SEEN_OK");
    }

    @Test
    void servedOpsJsPassesNodeSyntaxCheck() throws Exception {
        String body = getStatic("/ops.js");
        Path tmp = Files.createTempFile("ops-check", ".js");
        try {
            Files.writeString(tmp, body);
            Process proc = new ProcessBuilder("node", "--check", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("/ops.js must pass node --check. Output:%n%s", output)
                    .isZero();
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static final String NODE_HARNESS_PREFIX = """
        function assert(cond, msg) {
          if (!cond) throw new Error('ASSERTION FAILED: ' + (msg || ''));
        }
        async function flushMicrotasks() {
          for (let i = 0; i < 12; i++) await Promise.resolve();
          await new Promise(r => setTimeout(r, 50));
        }
        const __store = new Map();
        var localStorage = {
          getItem: (k) => __store.has(k) ? __store.get(k) : null,
          setItem: (k, v) => __store.set(k, String(v)),
          removeItem: (k) => __store.delete(k)
        };
        function __mkClassList() {
          const set = new Set();
          return {
            add: (...c) => c.forEach(x => set.add(x)),
            remove: (...c) => c.forEach(x => set.delete(x)),
            toggle: (c, force) => force === undefined ? (set.has(c) ? set.delete(c) : set.add(c)) : (force ? set.add(c) : set.delete(c)),
            contains: (c) => set.has(c)
          };
        }
        function __mkEl(tag) {
          const listeners = {};
          const el = {
            tagName: (tag || 'div').toUpperCase(),
            children: [],
            value: '',
            checked: false,
            disabled: false,
            textContent: '',
            _innerHTML: '',
            get innerHTML() { return el._innerHTML; },
            set innerHTML(v) { el._innerHTML = String(v); if (v === '') el.children = []; },
            style: {},
            dataset: {},
            selectedOptions: [],
            options: [],
            className: '',
            focus: () => {},
            classList: __mkClassList(),
            _attrs: {},
            setAttribute: (k, v) => { el._attrs[k] = String(v); },
            getAttribute: (k) => (k in el._attrs) ? el._attrs[k] : null,
            removeAttribute: (k) => { delete el._attrs[k]; },
            appendChild: (c) => { el.children.push(c); return c; },
            contains: () => false,
            querySelectorAll: () => [],
            closest: () => null,
            addEventListener: (ev, fn) => { (listeners[ev] = listeners[ev] || []).push(fn); },
            _fire: async (ev, e) => {
              const event = Object.assign({ preventDefault: () => {}, stopPropagation: () => {}, target: el }, e || {});
              for (const fn of (listeners[ev] || [])) await fn(event);
            }
          };
          return el;
        }
        const __els = {};
        var document = {
          readyState: 'complete',
          activeElement: null,
          body: __mkEl('body'),
          getElementById: (id) => (__els[id] = __els[id] || __mkEl('div')),
          querySelector: () => __mkEl('div'),
          querySelectorAll: () => [],
          createElement: (tag) => __mkEl(tag),
          addEventListener: () => {}
        };
        var setInterval = () => 1;
        var clearInterval = () => {};
        var window = {
          location: { search: '', pathname: '/', hash: '' },
          history: { replaceState: () => {} },
          addEventListener: () => {},
          dispatchEvent: () => {},
          confirm: () => true
        };
        var navigator = { onLine: true };
        var CustomEvent = function (name, opts) { return { name, detail: opts && opts.detail }; };
        function __jsonResp(status, body) {
          return {
            ok: status >= 200 && status < 300,
            status,
            headers: { get: (k) => String(k).toLowerCase() === 'content-type' ? 'application/json' : null },
            json: async () => body,
            text: async () => JSON.stringify(body)
          };
        }
        async function __defaultResp(url) {
          if (url.includes('/categories.json')) return __jsonResp(200, {});
          if (url.includes('/actuator/health')) return __jsonResp(200, { status: 'UP' });
          if (url.includes('/api/v1/sources/health')) return __jsonResp(200, { sources: [] });
          if (url.includes('/api/v1/clusters')) return __jsonResp(200, { clusters: [] });
          if (url.includes('/api/v1/items')) return __jsonResp(200, { items: [], total: 0, hasMore: false });
          return __jsonResp(200, {});
        }
        let __fetchHandler = __defaultResp;
        function __setFetchHandler(fn) { __fetchHandler = fn; }
        var fetch = async (url, opts) => __fetchHandler(String(url), opts);
        """;
}
