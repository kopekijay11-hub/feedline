// Feedline officials lane (latest-release board, Reader view).
// One card per official source: newest item + age, with an OVERDUE badge
// when the newest release is older than the source's expected interval
// in release-calendar.json. Standalone IIFE; fetches its own data.
(function () {
  var SOURCES = [
    'Federal Reserve Press Releases',
    'Bank of Canada Press Releases',
    'ECB Press Releases',
    'Bank of England News',
    'Bank of Japan News',
    'SNB News',
    'RBA Media Releases'
  ];
  var REFRESH_MS = 60000;

  function getJson(url) {
    return fetch(url, { headers: { 'Accept': 'application/json' } }).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.json();
    });
  }

  function el(tag, cls, text) {
    var n = document.createElement(tag);
    if (cls) n.className = cls;
    if (text != null) n.textContent = text;
    return n;
  }

  function ageText(iso) {
    if (!iso) return '—';
    var t = Date.parse(iso);
    if (isNaN(t)) return '—';
    var secs = Math.max(0, Math.floor((Date.now() - t) / 1000));
    if (secs < 60) return secs + 's ago';
    var mins = Math.floor(secs / 60);
    if (mins < 60) return mins + 'm ago';
    var hrs = Math.floor(mins / 60);
    if (hrs < 24) return hrs + 'h ago';
    return Math.floor(hrs / 24) + 'd ago';
  }

  function ageDays(iso) {
    var t = Date.parse(iso);
    if (isNaN(t)) return null;
    return (Date.now() - t) / 86400000;
  }

  function setState(text, stateName) {
    var s = document.getElementById('officials-state');
    if (!s) return;
    s.textContent = text;
    if (stateName) s.setAttribute('data-state', stateName);
    else s.removeAttribute('data-state');
  }

  function showError(msg) {
    var e = document.getElementById('officials-error');
    if (!e) return;
    e.textContent = msg;
    e.classList.remove('hidden');
  }

  function renderCard(name, entry, item) {
    var card = el('article', 'official-card');
    card.appendChild(el('h3', 'official-name', name));
    if (item) {
      var a = el('a', 'official-title', item.title);
      a.href = item.link;
      a.target = '_blank';
      a.rel = 'noopener';
      card.appendChild(a);
      var when = item.publishedAt || item.fetchedAt;
      card.appendChild(el('p', 'official-age muted', ageText(when)));
      var age = ageDays(when);
      if (age != null && entry && age > entry.intervalDays) {
        card.setAttribute('data-state', 'warn');
        card.appendChild(el('span', 'official-badge', 'OVERDUE'));
      }
    } else {
      card.appendChild(el('p', 'official-title muted', 'No items yet'));
      card.appendChild(el('p', 'official-age muted', '—'));
    }
    return card;
  }

  function load() {
    var body = document.getElementById('officials-body');
    if (!body) return;
    Promise.all([getJson('/release-calendar.json'), getJson('/api/v1/sources/health')])
      .then(function (results) {
        var calendar = results[0] || {};
        var health = results[1] || {};
        var byName = {};
        (health.sources || []).forEach(function (s) { byName[s.name] = s.id; });
        var jobs = SOURCES.map(function (name) {
          var id = byName[name];
          if (id == null) return Promise.resolve({ name: name, item: null, missing: true });
          return getJson('/api/v1/items?sources=' + id + '&size=1&sort=published')
            .then(function (data) {
              var items = Array.isArray(data.items) ? data.items : [];
              return { name: name, item: items.length ? items[0] : null };
            })
            .catch(function () { return { name: name, item: null, failed: true }; });
        });
        return Promise.all(jobs).then(function (cards) {
          body.textContent = '';
          cards.forEach(function (c) {
            var card = renderCard(c.name, calendar[c.name], c.item);
            if (c.missing) card.appendChild(el('p', 'official-age muted', 'Not configured'));
            if (c.failed) card.appendChild(el('p', 'official-age muted', 'Could not load latest release.'));
            body.appendChild(card);
          });
          setState('Live', 'ok');
        });
      })
      .catch(function (err) {
        showError('Could not load the release calendar: ' + err.message);
        setState('Error', 'warn');
      });
  }

  load();
  setInterval(load, REFRESH_MS);
})();
