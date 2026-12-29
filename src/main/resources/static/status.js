// Feedline dashboard status strip (pinned tiles above both views).
// Data arrives via CustomEvents dispatched by ops.js after each
// health refresh: 'fl-health' (sources/actuator/poll) and
// 'fl-outbox' (outbox counts, or null when unavailable).
(function () {
  var TILES = [
    { id: 'ss-sources', label: 'Sources' },
    { id: 'ss-poll', label: 'Last poll' },
    { id: 'ss-waiting', label: 'Outbox waiting' },
    { id: 'ss-poisoned', label: 'Outbox poisoned' },
    { id: 'ss-system', label: 'System' }
  ];
  var health = null;
  var outbox; // undefined = never reported, null = unavailable

  function setTile(id, text, stateName) {
    var root = document.getElementById(id);
    if (!root) return;
    var v = root.querySelector('.ss-value');
    if (v) v.textContent = text;
    if (stateName) root.setAttribute('data-state', stateName);
    else root.removeAttribute('data-state');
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

  function renderOpsBadge() {
    if (document.body.classList.contains('alerts-muted')) {
      var btn = document.getElementById('view-ops-btn');
      if (btn) btn.classList.remove('has-alerts');
      var badge = document.getElementById('ops-alert-count');
      if (badge) badge.remove();
      return;
    }
    var btn = document.getElementById('view-ops-btn');
    if (!btn) return;
    var needing = health && health.needing != null ? health.needing : 0;
    var poisoned = outbox ? outbox.poisonedCount : 0;
    var abnormal = needing > 0 || poisoned > 0 ||
      (health && health.actuatorOk === false) ||
      (health && health.heartbeatStale);
    var badge = document.getElementById('ops-alert-count');
    if (!abnormal) {
      btn.classList.remove('has-alerts');
      if (badge) badge.remove();
      return;
    }
    btn.classList.add('has-alerts');
    if (!badge) {
      badge = document.createElement('span');
      badge.id = 'ops-alert-count';
      btn.appendChild(badge);
    }
    var count = needing + poisoned;
    badge.textContent = count > 0 ? String(count) : '!';
  }

  function render() {
    if (!document.getElementById('ss-sources')) return;
    if (health && health.total != null) {
      setTile('ss-sources', health.up + '/' + health.total + ' up',
        health.needing > 0 ? 'warn' : 'ok');
      setTile('ss-poll', ageText(health.lastCompletedPollCycle),
        health.heartbeatStale ? 'warn' : null);
      if (health.actuatorOk === true) setTile('ss-system', 'UP', 'ok');
      else if (health.actuatorOk === false) setTile('ss-system', 'DOWN', 'bad');
      else setTile('ss-system', '…', null);
    }
    if (outbox) {
      setTile('ss-waiting', String(outbox.pendingCount), null);
      setTile('ss-poisoned', String(outbox.poisonedCount),
        outbox.poisonedCount > 0 ? 'bad' : 'ok');
    } else {
      setTile('ss-waiting', '—', null);
      setTile('ss-poisoned', '—', null);
    }
    renderOpsBadge();
  }

  function build() {
    var strip = document.getElementById('status-strip');
    if (!strip || strip.getAttribute('data-built')) return;
    strip.setAttribute('data-built', '1');
    TILES.forEach(function (t) {
      var d = document.createElement('div');
      d.className = 'ss-tile';
      d.id = t.id;
      var l = document.createElement('div');
      l.className = 'ss-label';
      l.textContent = t.label;
      var v = document.createElement('div');
      v.className = 'ss-value';
      v.textContent = '…';
      d.appendChild(l);
      d.appendChild(v);
      strip.appendChild(d);
    });
    window.addEventListener('fl-health', function (e) {
      health = e.detail || null;
      render();
    });
    window.addEventListener('fl-outbox', function (e) {
      outbox = e.detail || null;
      render();
    });
    window.setInterval(function () {
      if (health) {
        setTile('ss-poll', ageText(health.lastCompletedPollCycle),
          health.heartbeatStale ? 'warn' : null);
      }
    }, 30000);
    render();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', build);
  } else {
    build();
  }
})();
