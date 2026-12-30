package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hermetic seam tests for Job Tracker (operator-approved 2026-12-29):
 * DOM/CSS presence, mark/clear/switch state with snapshot persistence in localStorage,
 * Saved/Applied filter views with counts and expired-posting retention,
 * Skip hiding + Show skipped toggle, honest empty states, and ops.js syntax check.
 */
class JobTrackerSeamTest {

    private String getStatic(String path) throws Exception {
        String name = path.startsWith("/") ? path.substring(1) : path;
        return new ClassPathResource("static/" + name).getContentAsString(StandardCharsets.UTF_8);
    }

    private String runNodeWithOpsJs(String setupScript, String testScript) throws Exception {
        String opsJs = getStatic("/ops.js");
        String content = NODE_HARNESS_PREFIX + "\n" + setupScript + "\n" + opsJs + "\n" + testScript;
        Path tmp = Files.createTempFile("job-tracker", ".js");
        try {
            Files.writeString(tmp, content);
            Process proc = new ProcessBuilder("node", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String error = new String(proc.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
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
    void jobTrackerControlsAndStylesPresentInHtmlAndCss() throws Exception {
        String html = getStatic("/index.html");
        String css = getStatic("/ops.css");
        assertThat(html).contains("id=\"jobs-show-skipped\"");
        assertThat(html).contains("id=\"jobs-show-skipped-label\"");
        assertThat(html).contains("<th>Track</th>");
        assertThat(html).contains("colspan=\"5\"");

        assertThat(css).contains(".job-show-skipped");
        assertThat(css).contains(".job-actions");
        assertThat(css).contains(".job-action-btn");
        assertThat(css).contains(".job-state-badge");
        assertThat(css).contains(".job-row-skipped");
    }

    @Test
    void markClearSwitchAndPersistSnapshotInLocalStorage() throws Exception {
        String setup = """
            __setFetchHandler(async (url) => {
              if (url.includes('/api/v1/sources/health')) {
                return __jsonResp(200, { sources: [{ id: 10, name: 'Canada Job Bank Ottawa' }] });
              }
              if (url.includes('/api/v1/items') && url.includes('category=Jobs')) {
                return __jsonResp(200, {
                  items: [{
                    id: 901,
                    sourceId: 10,
                    guid: 'jb-ott-901',
                    link: 'https://www.jobbank.gc.ca/jobsearch/jobposting/901',
                    title: 'Senior Java Developer',
                    summary: 'Ottawa hybrid role',
                    publishedAt: '2026-12-29T15:00:00Z'
                  }],
                  total: 1,
                  hasMore: false
                });
              }
              return __defaultResp(url);
            });
            """;
        String script = """
            (async () => {
              await flushMicrotasks();
              const body = document.getElementById('jobs-body');
              assert(body.innerHTML.includes('Senior Java Developer'), 'job row should render');
              const key = 'guid:10:jb-ott-901';

              // Mark Saved
              await body._fire('click', { target: { dataset: { jobAction: 'saved', jobKey: key } } });
              let stored = JSON.parse(localStorage.getItem('fl_job_tracker'));
              assert(stored[key].state === 'saved', 'state should be saved');
              assert(stored[key].title === 'Senior Java Developer', 'title snapshot stored');
              assert(stored[key].source === 'Canada Job Bank Ottawa', 'source snapshot stored');
              assert(stored[key].link === 'https://www.jobbank.gc.ca/jobsearch/jobposting/901', 'link snapshot stored');
              assert(typeof stored[key].markedAt === 'string' && stored[key].markedAt.length > 0, 'markedAt stored');
              assert(body.innerHTML.includes('data-job-state="saved"'), 'Saved badge visible in All view');

              // Switch to Applied
              await body._fire('click', { target: { dataset: { jobAction: 'applied', jobKey: key } } });
              stored = JSON.parse(localStorage.getItem('fl_job_tracker'));
              assert(stored[key].state === 'applied', 'state should switch to applied');
              assert(body.innerHTML.includes('data-job-state="applied"'), 'Applied badge visible in All view');

              // Toggle off Applied -> cleared
              await body._fire('click', { target: { dataset: { jobAction: 'applied', jobKey: key } } });
              stored = JSON.parse(localStorage.getItem('fl_job_tracker'));
              assert(!stored[key], 'toggling same state should clear entry');
              assert(!body.innerHTML.includes('data-job-state='), 'badge should be removed after clear');

              console.log('MARK_CLEAR_SWITCH_OK');
            })();
            """;
        String out = runNodeWithOpsJs(setup, script);
        assertThat(out).contains("MARK_CLEAR_SWITCH_OK");
    }

    @Test
    void savedAndAppliedFilterViewsShowCountsRetainExpiredAndHonestEmptyStates() throws Exception {
        String setup = """
            localStorage.setItem('fl_job_tracker', JSON.stringify({
              'guid:10:expired-1': {
                key: 'guid:10:expired-1',
                state: 'saved',
                title: 'Expired Platform Engineer',
                source: 'We Work Remotely',
                link: 'https://weworkremotely.com/jobs/expired-1',
                publishedAt: '2026-12-20T12:00:00Z',
                markedAt: '2026-12-28T10:00:00Z'
              },
              'link:https://example.com/job/2': {
                key: 'link:https://example.com/job/2',
                state: 'applied',
                title: 'Staff Backend Engineer',
                source: 'Himalaya',
                link: 'https://example.com/job/2',
                publishedAt: '2026-12-25T12:00:00Z',
                markedAt: '2026-12-29T09:00:00Z'
              }
            }));
            __setFetchHandler(async (url) => {
              if (url.includes('/api/v1/items') && url.includes('category=Jobs')) {
                return __jsonResp(200, { items: [], total: 0, hasMore: false });
              }
              return __defaultResp(url);
            });
            """;
        String script = """
            (async () => {
              await flushMicrotasks();
              const chips = document.getElementById('jobs-chips').children;
              const byFilter = {};
              for (const c of chips) byFilter[c.dataset.jobFilter] = c;
              assert(byFilter['Saved'].textContent === 'Saved (1)', 'Saved chip count: ' + byFilter['Saved'].textContent);
              assert(byFilter['Applied'].textContent === 'Applied (1)', 'Applied chip count: ' + byFilter['Applied'].textContent);

              // Click Saved chip -> renders expired posting from localStorage snapshot
              await byFilter['Saved']._fire('click');
              await flushMicrotasks();
              const body = document.getElementById('jobs-body');
              assert(body.innerHTML.includes('Expired Platform Engineer'), 'expired saved job must still render');
              assert(body.innerHTML.includes('We Work Remotely'), 'retained source must render');
              assert(!body.innerHTML.includes('Staff Backend Engineer'), 'applied job should not appear in Saved view');

              // Search inside Saved view with no match -> honest empty state
              const q = document.getElementById('jobs-q');
              q.value = 'NonexistentRole';
              await document.getElementById('jobs-form')._fire('submit');
              assert(body.innerHTML.includes('No saved job postings match'), 'honest search empty state in Saved view');

              // Clear search and switch to Applied -> shows Applied posting
              q.value = '';
              await byFilter['Applied']._fire('click');
              await flushMicrotasks();
              assert(body.innerHTML.includes('Staff Backend Engineer'), 'applied job should render in Applied view');

              // Clear the Applied posting -> honest empty state for Applied
              await body._fire('click', { target: { dataset: { jobAction: 'applied', jobKey: 'link:https://example.com/job/2' } } });
              assert(body.innerHTML.includes('No applied job postings yet'), 'honest empty state when 0 applied');
              const updatedChips = {};
              for (const c of document.getElementById('jobs-chips').children) updatedChips[c.dataset.jobFilter] = c;
              assert(updatedChips['Applied'].textContent === 'Applied (0)', 'Applied chip count updates to 0');

              console.log('SAVED_APPLIED_VIEWS_OK');
            })();
            """;
        String out = runNodeWithOpsJs(setup, script);
        assertThat(out).contains("SAVED_APPLIED_VIEWS_OK");
    }

    @Test
    void skipHidesFromDefaultViewsAndShowSkippedToggleReveals() throws Exception {
        String setup = """
            __setFetchHandler(async (url) => {
              if (url.includes('/api/v1/sources/health')) {
                return __jsonResp(200, { sources: [{ id: 11, name: 'We Work Remotely' }] });
              }
              if (url.includes('/api/v1/items') && url.includes('category=Jobs')) {
                return __jsonResp(200, {
                  items: [
                    { id: 1, sourceId: 11, guid: 'h-1', link: 'https://weworkremotely.com/jobs/1', title: 'Visible Saved Role', publishedAt: '2026-12-29T16:00:00Z' },
                    { id: 2, sourceId: 11, guid: 'h-2', link: 'https://weworkremotely.com/jobs/2', title: 'Skipped Role', publishedAt: '2026-12-29T15:00:00Z' }
                  ],
                  total: 2,
                  hasMore: false
                });
              }
              return __defaultResp(url);
            });
            localStorage.setItem('fl_job_tracker', JSON.stringify({
              'guid:11:h-1': { key: 'guid:11:h-1', state: 'saved', title: 'Visible Saved Role', source: 'We Work Remotely', link: 'https://weworkremotely.com/jobs/1', markedAt: '2026-12-29T16:05:00Z' }
            }));
            """;
        String script = """
            (async () => {
              await flushMicrotasks();
              const body = document.getElementById('jobs-body');
              assert(body.innerHTML.includes('Visible Saved Role'), 'saved role should remain visible');
              assert(body.innerHTML.includes('Skipped Role'), 'unskipped role should be visible initially');

              // Skip h-2 -> hidden immediately in default All view
              await body._fire('click', { target: { dataset: { jobAction: 'skip', jobKey: 'guid:11:h-2' } } });
              assert(!body.innerHTML.includes('Skipped Role'), 'skipped role must be hidden by default');
              assert(body.innerHTML.includes('Visible Saved Role'), 'saved role must remain visible');
              assert(document.getElementById('jobs-summary').textContent.includes('1 skipped hidden'), 'summary reports skipped hidden');
              assert(document.getElementById('jobs-show-skipped-label').textContent === 'Show skipped (1)', 'label shows skipped count');

              // Toggle Show skipped ON -> reveals skipped role with Skipped badge
              const toggle = document.getElementById('jobs-show-skipped');
              toggle.checked = true;
              await toggle._fire('change');
              assert(body.innerHTML.includes('Skipped Role'), 'skipped role must appear when Show skipped is ON');
              assert(body.innerHTML.includes('data-job-state="skip"'), 'Skipped badge shown');
              assert(localStorage.getItem('fl_jobs_show_skipped') === 'true', 'showSkipped persisted');

              console.log('SKIP_AND_TOGGLE_OK');
            })();
            """;
        String out = runNodeWithOpsJs(setup, script);
        assertThat(out).contains("SKIP_AND_TOGGLE_OK");
    }

    @Test
    void servedOpsJsPassesNodeSyntaxCheck() throws Exception {
        String body = getStatic("/ops.js");
        Path tmp = Files.createTempFile("ops-check", ".js");
        try {
            Files.writeString(tmp, body);
            Process proc = new ProcessBuilder("node", "--check", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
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
