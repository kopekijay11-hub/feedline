// Feedline dashboard status strip (one-line health summary directly under the top bar).
// Data arrives via CustomEvents dispatched by ops.js after each
// health refresh: 'fl-health' (sources/actuator/poll) and
// 'fl-outbox' (outbox counts, or null when unavailable).
(function () {
  var health = null;
  var outbox; // undefined = never reported, null = unavailable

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

  function stripStateName() {
    if (!health) return 'loading';
    if (health.offline) return 'degraded';
    if (health.actuatorOk === false) return 'down';
    if (health.needing > 0 || health.heartbeatStale) return 'degraded';
    return 'ok';
  }

  function stripLine() {
    if (!health || (health.total == null && health.actuatorOk !== true && health.actuatorOk !== false)) {
      return 'Checking service health…';
    }
    if (health.offline) {
      return '● Offline — no network connection';
    }
    var parts = [];
    if (health.actuatorOk === false) {
      parts.push('● Service health down');
    } else if (health.needing > 0) {
      parts.push('● ' + health.needing + ' of ' + health.total + ' sources need attention');
    } else if (health.heartbeatStale) {
      parts.push('● Polling heartbeat is stale');
    } else {
      parts.push('● All sources healthy');
    }
    if (health.total != null && health.up != null) {
      parts.push(health.up + '/' + health.total + ' up');
    }
    parts.push('last poll ' + ageText(health.lastCompletedPollCycle));
    if (health.actuatorOk === true) {
      parts.push('SYSTEM UP');
    } else {
      parts.push('SYSTEM DOWN');
    }
    if (outbox) {
      if (outbox.pendingCount > 0) parts.push('Outbox waiting: ' + outbox.pendingCount);
      if (outbox.poisonedCount > 0) parts.push('Outbox poisoned: ' + outbox.poisonedCount);
    }
    return parts.join(' · ');
  }

  function render() {
    var strip = document.getElementById('status-strip');
    if (!strip) return;
    var stateName = stripStateName();
    if (document.body.classList.contains('alerts-muted')) stateName = 'muted';
    strip.textContent = stripLine();
    strip.setAttribute('data-state', stateName);
    renderOpsBadge();
  }

  function build() {
    var strip = document.getElementById('status-strip');
    if (!strip || strip.getAttribute('data-built')) return;
    strip.setAttribute('data-built', '1');
    window.addEventListener('fl-health', function (e) {
      health = e.detail || null;
      render();
    });
    window.addEventListener('fl-outbox', function (e) {
      outbox = e.detail || null;
      render();
    });
    window.setInterval(function () {
      if (health) render();
    }, 30000);
    render();
  }

  window.refreshStatusStrip = render;

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', build);
  } else {
    build();
  }
})();
