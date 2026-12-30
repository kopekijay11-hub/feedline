package ca.feedline;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hermetic Node.js seam test for {@code static/officials.js}:
 * - verifies all 7 official sources query {@code sort=published&size=1}
 * - verifies BoC 20d item is not marked OVERDUE (inside 30d interval)
 * - verifies OVERDUE boundary just below and just above {@code intervalDays}
 * - verifies {@code null} {@code publishedAt} falls back to {@code fetchedAt}
 */
class OfficialsJsSeamTest {

    private String readStatic(String name) throws Exception {
        return new ClassPathResource("static/" + name).getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void officialsJsQueriesPublishedSortForAll7AndComputesOverdueFromSelectedItem() throws Exception {
        String officialsJs = readStatic("officials.js");
        String calendarJson = readStatic("release-calendar.json");

        String harness = buildHarness(calendarJson) + "\n" + officialsJs + "\n" + CHECKS;
        Path tmp = Files.createTempFile("officials-seam", ".js");
        try {
            Files.writeString(tmp, harness);
            Process proc = new ProcessBuilder("node", tmp.toString()).start();
            String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String error = new String(proc.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            int exit = proc.waitFor();
            assertThat(exit)
                    .as("officials.js harness output:%n%s%s", output, error)
                    .isZero();
            assertThat(output).contains("OFFICIALS_SEAM_OK");
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String buildHarness(String calendarJson) {
        return """
var __calendar = %s;
var __requestedUrls = [];
var __els = {};
var __now = Date.parse('2026-12-29T12:00:00Z');
Date.now = function () { return __now; };

function __mkEl(tag) {
  return {
    tagName: tag || 'div',
    className: '',
    textContent: '',
    children: [],
    attrs: {},
    classList: {
      add: function () {},
      remove: function () {}
    },
    appendChild: function (c) { this.children.push(c); return c; },
    setAttribute: function (k, v) { this.attrs[k] = String(v); },
    getAttribute: function (k) { return (k in this.attrs) ? this.attrs[k] : null; },
    removeAttribute: function (k) { delete this.attrs[k]; }
  };
}

__els['officials-body'] = __mkEl('div');
__els['officials-state'] = __mkEl('span');
__els['officials-error'] = __mkEl('div');

var document = {
  getElementById: function (id) { return __els[id] || null; },
  createElement: function (tag) { return __mkEl(tag); }
};
function setInterval() { return 0; }

var __sources = [
  { id: 101, name: 'Federal Reserve Press Releases' },
  { id: 102, name: 'Bank of Canada Press Releases' },
  { id: 103, name: 'ECB Press Releases' },
  { id: 104, name: 'Bank of England News' },
  { id: 105, name: 'Bank of Japan News' },
  { id: 106, name: 'SNB News' },
  { id: 107, name: 'RBA Media Releases' }
];

function daysAgoIso(days) {
  return new Date(__now - days * 86400000).toISOString();
}

var __itemsBySource = {
  '101': [{ id: 1, title: 'Fed 29.9d', link: 'https://example.test/fed', publishedAt: daysAgoIso(29.9), fetchedAt: daysAgoIso(1) }],
  '102': [{ id: 2, title: 'BoC Dec 9 Rate', link: 'https://example.test/boc', publishedAt: daysAgoIso(20.0), fetchedAt: daysAgoIso(8) }],
  '103': [{ id: 3, title: 'ECB 6.9d', link: 'https://example.test/ecb', publishedAt: daysAgoIso(6.9), fetchedAt: daysAgoIso(1) }],
  '104': [{ id: 4, title: 'BoE 7.1d overdue', link: 'https://example.test/boe', publishedAt: daysAgoIso(7.1), fetchedAt: daysAgoIso(1) }],
  '105': [{ id: 5, title: 'BoJ null pub 2d fetch', link: 'https://example.test/boj', publishedAt: null, fetchedAt: daysAgoIso(2.0) }],
  '106': [{ id: 6, title: 'SNB null pub 8d fetch overdue', link: 'https://example.test/snb', publishedAt: null, fetchedAt: daysAgoIso(8.0) }],
  '107': [{ id: 7, title: 'RBA 30.1d overdue', link: 'https://example.test/rba', publishedAt: daysAgoIso(30.1), fetchedAt: daysAgoIso(1) }]
};

function fetch(url) {
  __requestedUrls.push(url);
  if (url === '/release-calendar.json') {
    return Promise.resolve({ ok: true, json: function () { return Promise.resolve(__calendar); } });
  }
  if (url === '/api/v1/sources/health') {
    return Promise.resolve({ ok: true, json: function () { return Promise.resolve({ sources: __sources }); } });
  }
  var m = url.match(/^\\/api\\/v1\\/items\\?sources=(\\d+)&size=1&sort=published$/);
  if (m) {
    var list = __itemsBySource[m[1]] || [];
    return Promise.resolve({ ok: true, json: function () { return Promise.resolve({ items: list }); } });
  }
  return Promise.reject(new Error('Unexpected URL: ' + url));
}
""".formatted(calendarJson);
    }

    private static final String CHECKS = """
setTimeout(function () {
  var itemUrls = __requestedUrls.filter(function (u) { return u.indexOf('/api/v1/items') === 0; });
  if (itemUrls.length !== 7) {
    console.error('Expected 7 item queries, got ' + itemUrls.length + ': ' + JSON.stringify(itemUrls));
    process.exit(1);
  }
  itemUrls.forEach(function (u) {
    if (u.indexOf('&size=1&sort=published') === -1) {
      console.error('Missing sort=published&size=1 in ' + u);
      process.exit(1);
    }
  });

  var cards = __els['officials-body'].children;
  if (cards.length !== 7) {
    console.error('Expected 7 rendered cards, got ' + cards.length);
    process.exit(1);
  }

  function cardByName(name) {
    return cards.find(function (c) { return c.children[0] && c.children[0].textContent === name; });
  }
  function hasOverdue(card) {
    return card.children.some(function (c) { return c.className === 'official-badge' && c.textContent === 'OVERDUE'; });
  }
  function ageLabel(card) {
    var p = card.children.find(function (c) { return c.className && c.className.indexOf('official-age') !== -1; });
    return p ? p.textContent : null;
  }

  var cases = [
    { name: 'Federal Reserve Press Releases', overdue: false, age: '29d ago' },
    { name: 'Bank of Canada Press Releases', overdue: false, age: '20d ago' },
    { name: 'ECB Press Releases', overdue: false, age: '6d ago' },
    { name: 'Bank of England News', overdue: true, age: '7d ago' },
    { name: 'Bank of Japan News', overdue: false, age: '2d ago' },
    { name: 'SNB News', overdue: true, age: '8d ago' },
    { name: 'RBA Media Releases', overdue: true, age: '30d ago' }
  ];

  cases.forEach(function (tc) {
    var card = cardByName(tc.name);
    if (!card) {
      console.error('Missing card for ' + tc.name);
      process.exit(1);
    }
    if (hasOverdue(card) !== tc.overdue) {
      console.error('OVERDUE mismatch for ' + tc.name + ': expected ' + tc.overdue + ', got ' + hasOverdue(card));
      process.exit(1);
    }
    if (tc.overdue && card.getAttribute('data-state') !== 'warn') {
      console.error('Expected data-state=warn for ' + tc.name);
      process.exit(1);
    }
    if (!tc.overdue && card.getAttribute('data-state') != null) {
      console.error('Unexpected data-state for ' + tc.name + ': ' + card.getAttribute('data-state'));
      process.exit(1);
    }
    if (ageLabel(card) !== tc.age) {
      console.error('Age mismatch for ' + tc.name + ': expected ' + tc.age + ', got ' + ageLabel(card));
      process.exit(1);
    }
  });

  console.log('OFFICIALS_SEAM_OK');
}, 50);
""";
}
