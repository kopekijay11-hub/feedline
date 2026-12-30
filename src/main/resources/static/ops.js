(() => {
  'use strict';

  const CATEGORY_ORDER = ['All', 'World', 'Trading', 'Canada', 'United States', 'Europe', 'Asia-Pacific', 'Technology', 'Official Releases', 'Company News', 'Jobs', 'Sports', 'Ottawa', 'Other'];
  const JOB_FILTERS = ['All', 'Ottawa', 'Software', 'Remote'];
  const JOB_STATE_FILTERS = ['Saved', 'Applied'];
  const JOB_TRACKER_KEY = 'fl_job_tracker';
  const JOB_SHOW_SKIPPED_KEY = 'fl_jobs_show_skipped';
  const JOB_FILTER_OF_SOURCE = {
    'Canada Job Bank Ottawa': 'Ottawa',
    'Canada Job Bank Software': 'Software',
    'We Work Remotely': 'Remote',
    'Canada Job Bank Remote': 'Remote',
    'Canada Job Bank Ottawa Remote': 'Remote',
  };
  const SPORTS_LEAGUES = ['All', 'NHL', 'NBA', 'NFL', 'MLB', 'Golf', 'Soccer'];
  const SPORTS_LEAGUE_OF_SOURCE = {
    'ESPN NHL': 'NHL',
    'ESPN NBA': 'NBA',
    'ESPN NFL': 'NFL',
    'ESPN MLB': 'MLB',
    'ESPN Golf': 'Golf',
    'BBC Sport': 'Soccer',
  };

  const state = {
    adminKey: '',
    autoRefresh: true,
    refreshTimer: null,
    itemsCursor: null,
    itemsCursorStack: [],
    itemsLastQuery: null,
    adminBusy: false,
    actuatorOk: null,
    lastSources: null,
    lastSourcesAggregate: null,
    lastScorecards: [],
    categories: {},
    selectedSourceIds: new Set(),
    selectedJobFilter: 'All',
    selectedSportsLeague: 'All',
    offline: false,
    panel: {
      health: { lastUpdated: null, hasData: false },
      sources: { lastUpdated: null, hasData: false },
      items: { lastUpdated: null, hasData: false },
      clusters: { lastUpdated: null, hasData: false },
      importance: { lastUpdated: null, hasData: false },
      jobs: { lastUpdated: null, hasData: false },
      sports: { lastUpdated: null, hasData: false },
      weather: { lastUpdated: null, hasData: false },
      admin: { lastUpdated: null, hasData: false },
    },
    expandedCluster: null,
    expandedItem: null,
    topStories: false,
    clusterMembersCache: new Map(),
    clusterSort: { clusters: null, importance: null },
    lastClusters: { clusters: [], importance: [] },
    muted: false,
    density: 'comfortable',
    streamsOn: true,
    globalSearchQuery: null,
    globalSearchTimer: null,
    searchRestoreView: 'reader',
    weatherTab: (function () {
      try {
        const t = localStorage.getItem('feedline.weather.tab');
        return (t === 'local' || t === 'national' || t === 'world') ? t : 'local';
      } catch (_) { return 'local'; }
    })(),
    weatherLocalArea: (function () {
      try {
        const a = localStorage.getItem('feedline.weather.localArea');
        return ['ottawa', 'gatineau', 'kingston', 'cornwall'].includes(a) ? a : 'ottawa';
      } catch (_) { return 'ottawa'; }
    })(),
    weatherSelectedCity: { national: 'toronto', world: 'newyork' },
    weatherTierCache: { national: null, world: null },
    lastSearchItems: [],
    savedSearches: [],
    savedSearchStatus: {},
    savedSearchUndo: null,
    jobTracker: {},
    showSkippedJobs: false,
    lastJobsFeedItems: [],
    lastJobsFeedTotal: 0,
    lastJobsFeedHasMore: false,
    jobRowSnapshots: new Map(),
  };

  const SAVED_SEARCHES_KEY = 'fl_saved_searches';
  const SAVED_SEARCH_MAX_SEEN_IDS = 200;

  function readLocal(key, fallback) {
    try {
      var raw = localStorage.getItem(key);
      if (raw == null) return fallback;
      return JSON.parse(raw);
    } catch (e) {
      return fallback;
    }
  }

  function writeLocal(key, value) {
    try { localStorage.setItem(key, JSON.stringify(value)); } catch (e) {}
  }

  state.muted = readLocal('fl_muted', false);
  state.density = readLocal('fl_density', 'comfortable');
  state.streamsOn = readLocal('fl_streams', true) !== false;
  state.showSkippedJobs = readLocal(JOB_SHOW_SKIPPED_KEY, false) === true;
  (function initJobTrackerState() {
    const raw = readLocal(JOB_TRACKER_KEY, {});
    if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
      state.jobTracker = raw;
    }
  })();

  const el = (id) => document.getElementById(id);
  const ui = {
    adminKey: el('admin-key'),
    saveKey: el('save-key'),
    clearKey: el('clear-key'),
    autoRefresh: el('auto-refresh'),
    refreshAll: el('refresh-all'),
    pauseBtn: el('pause-btn'),
    muteBtn: el('mute-btn'),
    densityBtn: el('density-btn'),
    streamsBtn: el('streams-btn'),
    globalSearch: el('global-search'),
    globalSearchClear: el('global-search-clear'),
    topbarHealth: el('topbar-health'),
    searchResults: el('search-results'),
    searchClear: el('search-clear'),
    searchCount: el('search-count'),
    searchBody: el('search-results-body'),
    searchError: el('search-error'),
    saveSearchBtn: el('save-search-btn'),
    savedSearchesBar: el('saved-searches-bar'),
    savedSearchesChips: el('saved-searches-chips'),
    savedSearchesUndo: el('saved-searches-undo'),
    actuatorStatus: el('actuator-status'),
    actuatorDetail: el('actuator-detail'),
    outboxPending: el('outbox-pending'),
    outboxPublished: el('outbox-published'),
    outboxPoison: el('outbox-poison'),
    healthUpdated: el('health-updated'),
    healthError: el('health-error'),
    healthState: el('health-state'),
    sourcesBody: el('sources-body'),
    sourcesSummary: el('sources-summary'),
    sourcesError: el('sources-error'),
    sourcesState: el('sources-state'),
    itemsForm: el('items-form'),
    itemsBody: el('items-body'),
    itemsSummary: el('items-summary'),
    itemsError: el('items-error'),
    itemsState: el('items-state'),
    clustersBody: el('clusters-body'),
    clustersState: el('clusters-state'),
    clustersSummary: el('clusters-summary'),
    clustersError: el('clusters-error'),
    importanceBody: el('importance-body'),
    importanceState: el('importance-state'),
    importanceSummary: el('importance-summary'),
    importanceError: el('importance-error'),
    itemsPageMeta: el('items-page-meta'),
    itemsPrev: el('items-prev'),
    itemsNext: el('items-next'),
    itemsReset: el('items-reset'),
    topStories: el('top-stories'),
    filterSource: el('filter-source'),
    categoryChips: el('category-chips'),
    filterSources: el('filter-sources'),
    filterQ: el('filter-q'),
    filterFrom: el('filter-from'),
    filterTo: el('filter-to'),
    filterSize: el('filter-size'),
    jobsForm: el('jobs-form'),
    jobsBody: el('jobs-body'),
    jobsSummary: el('jobs-summary'),
    jobsError: el('jobs-error'),
    jobsState: el('jobs-state'),
    jobsChips: el('jobs-chips'),
    jobsQ: el('jobs-q'),
    jobsReset: el('jobs-reset'),
    jobsShowSkipped: el('jobs-show-skipped'),
    jobsShowSkippedLabel: el('jobs-show-skipped-label'),
    jobsPageMeta: el('jobs-page-meta'),
    sportsForm: el('sports-form'),
    sportsBody: el('sports-body'),
    sportsSummary: el('sports-summary'),
    sportsError: el('sports-error'),
    sportsState: el('sports-state'),
    sportsChips: el('sports-chips'),
    sportsQ: el('sports-q'),
    sportsReset: el('sports-reset'),
    sportsPageMeta: el('sports-page-meta'),
    weatherBody: el('weather-body'),
    weatherState: el('weather-state'),
    weatherUpdated: el('weather-updated'),
    weatherError: el('weather-error'),
    poisonBody: el('poison-body'),
    poisonTopic: el('poison-topic'),
    poisonLimit: el('poison-limit'),
    poisonRefresh: el('poison-refresh'),
    replayBatch: el('replay-batch'),
    cleanupPublished: el('cleanup-published'),
    adminError: el('admin-error'),
    adminSummary: el('admin-summary'),
    adminState: el('admin-state'),
  };

  function esc(value) {
    return String(value == null ? '' : value)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  const OPERATOR_TIME_ZONE = 'America/Toronto';
  const easternFmt = new Intl.DateTimeFormat('en-CA', {
    timeZone: OPERATOR_TIME_ZONE,
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
    hour12: false, timeZoneName: 'short'
  });
  function fmtEastern(d) {
    return easternFmt.format(d).replace(',', '');
  }

  function fmtTime(value) {
    if (!value) return '<span class="muted">—</span>';
    const d = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(d.getTime())) return `<span class="mono">${esc(value)}</span>`;
    return `<span class="mono" title="${esc(value instanceof Date ? value.toISOString() : value)}">${esc(fmtEastern(d))}</span>`;
  }

  function fmtNumber(value) {
    return value == null ? '—' : String(value);
  }

  function nowIso() {
    return new Date().toISOString();
  }

  function fmtClock(d) {
    if (!d) return '';
    const dt = d instanceof Date ? d : new Date(d);
    return fmtEastern(dt);
  }

  function showError(target, err) {
    const msg = formatError(err);
    target.textContent = msg;
    target.classList.remove('hidden');
  }

  function clearError(target) {
    target.textContent = '';
    target.classList.add('hidden');
  }

  function banner(msg, isError) {
    // Transient message in the one-line status strip; restore the
    // health line after the timeout.
    var strip = document.getElementById('status-strip');
    if (strip) strip.textContent = msg;
    clearTimeout(banner._timer);
    banner._timer = setTimeout(() => {
      if (strip && typeof window.refreshStatusStrip === 'function') window.refreshStatusStrip();
    }, 4000);
  }

  function formatError(err) {
    if (!err) return 'Unknown error';
    if (typeof err === 'string') return err;
    const parts = [];
    if (err.status) parts.push(`HTTP ${err.status}`);
    if (err.title) parts.push(err.title);
    if (err.detail) parts.push(err.detail);
    if (err.message && !err.detail) parts.push(err.message);
    if (err.errors && Array.isArray(err.errors)) parts.push(err.errors.map(e => e.detail || e.message || JSON.stringify(e)).join('; '));
    if (parts.length === 0 && err.body) parts.push(String(err.body).slice(0, 500));
    return parts.join(' — ') || 'Request failed';
  }

  async function fetchJson(url, options = {}) {
    const headers = new Headers(options.headers || {});
    headers.set('Accept', 'application/json, application/problem+json');
    if (options.admin) {
      if (!state.adminKey) {
        throw { status: 401, title: 'Admin key required', detail: 'Enter an X-Admin-Token to use admin endpoints. The key is kept in browser memory only.' };
      }
      headers.set('X-Admin-Token', state.adminKey);
    }
    if (options.body && !headers.has('Content-Type')) {
      headers.set('Content-Type', 'application/json');
    }
    let res;
    try {
      res = await fetch(url, { ...options, headers, cache: 'no-store' });
    } catch (e) {
      state.offline = true;
      throw { offline: true, title: 'Network error', detail: e.message || String(e) };
    }
    if (res.headers.get('x-offline') === 'true') {
      state.offline = true;
      throw {
        offline: true,
        status: res.status,
        title: 'Offline',
        detail: 'No network connection — data is not live',
        body: res.body,
      };
    }
    state.offline = false;
    const ct = res.headers.get('content-type') || '';
    let body = null;
    let text = '';
    if (ct.includes('json')) {
      try { body = await res.json(); } catch (_) { body = null; }
    } else {
      try { text = await res.text(); } catch (_) { text = ''; }
    }
    if (!res.ok) {
      const problem = (body && typeof body === 'object') ? body : {};
      throw {
        status: res.status,
        title: problem.title || res.statusText || 'Request failed',
        detail: problem.detail || problem.message || text || '',
        body: body || text,
        problem,
      };
    }
    return body;
  }

  function setDefaultWindow() {
    const now = new Date();
    const from = new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000);
    ui.filterTo.value = now.toISOString();
    ui.filterFrom.value = from.toISOString();
    if (!ui.filterSize.value) ui.filterSize.value = '50';
  }

  function badge(status) {
    const s = String(status || 'UNKNOWN').toUpperCase();
    let cls = 'unknown';
    if (s === 'UP' || s === 'OK' || s === 'HEALTHY' || s === 'CURRENT') cls = 'up';
    else if (s === 'DEGRADED' || s === 'STALE') cls = 'degraded';
    else if (s === 'DOWN' || s === 'BACKOFF' || s === 'ERROR') cls = 'down';
    else if (s === 'DISABLED') cls = 'disabled';
    return `<span class="badge ${cls}">${esc(s)}</span>`;
  }

  function setPanelState(name, status, text) {
    const elState = ui[name + 'State'];
    if (!elState) return;
    elState.classList.remove('state-loading', 'state-ready', 'state-empty', 'state-error', 'state-stale', 'state-offline');
    elState.classList.add('state-' + status);
    if (text != null) elState.textContent = text;
    else {
      const labels = { loading: 'Loading…', ready: 'Up to date', empty: 'Empty', error: 'Error', stale: 'Stale', offline: 'Offline' };
      elState.textContent = labels[status] || status;
    }
    const panel = document.querySelector(`[data-panel="${name}"]`);
    if (panel) {
      panel.classList.remove('is-loading', 'is-ready', 'is-empty', 'is-error', 'is-stale', 'is-offline');
      panel.classList.add('is-' + status);
      panel.setAttribute('data-state', status);
    }
  }

  function safeHttpUrl(value) {
    if (!value) return null;
    try {
      const u = new URL(String(value));
      if (u.protocol === 'http:' || u.protocol === 'https:') return u.href;
      return null;
    } catch (_) {
      return null;
    }
  }

  // Shared member rendering for panel row expansion and item badge expansion.
  // Feed-supplied strings pass through esc(); titles become links only when the
  // member link passes safeHttpUrl, otherwise escaped text.
  function clusterMembersHtml(members) {
    const list = Array.isArray(members) ? members : [];
    if (list.length === 0) return '<div class="empty">No members.</div>';
    return list.map(m => {
      const sourceName = esc(m == null ? '' : (m.sourceName || ''));
      const title = esc(m == null ? '' : (m.title || '—'));
      const link = m == null ? null : safeHttpUrl(m.link);
      const titleHtml = link
        ? `<a class="link mono" href="${esc(link)}" target="_blank" rel="noopener noreferrer">${title}</a>`
        : `<span class="mono">${title}</span>`;
      return `<div class="cluster-member"><span class="cluster-source">${sourceName}</span> ${titleHtml}</div>`;
    }).join('');
  }

  function adminClosedMessage(err) {
    if (err && err.status === 401) {
      if (!state.adminKey) {
        return 'Admin API is closed: the server has no FEED_ADMIN_API_KEY configured (or it is missing). This is by design. Set FEED_ADMIN_API_KEY on the server to enable admin actions.';
      }
      return 'Admin key rejected (401). Check that it matches the server FEED_ADMIN_API_KEY.';
    }
    if (err && err.status === 403) {
      return 'Admin access forbidden (403).';
    }
    return null;
  }

  function preserveScroll(wrap, fn) {
    if (!wrap) return fn();
    const top = wrap.scrollTop;
    const left = wrap.scrollLeft;
    const r = fn();
    requestAnimationFrame(() => { wrap.scrollTop = top; wrap.scrollLeft = left; });
    return r;
  }

  async function loadActuator() {
    try {
      const data = await fetchJson('/actuator/health');
      const status = String(data.status || 'UNKNOWN').toUpperCase();
      ui.actuatorStatus.innerHTML = badge(status);
      const components = data.components ? Object.keys(data.components).join(', ') : 'no details exposed';
      ui.actuatorDetail.textContent = `Components: ${components}`;
      clearError(ui.healthError);
      state.actuatorOk = true;
      return true;
    } catch (err) {
      if (err && err.offline) {
        ui.actuatorStatus.innerHTML = badge('DOWN');
        ui.actuatorDetail.textContent = 'Offline — no network';
        state.actuatorOk = false;
        throw err;
      }
      ui.actuatorStatus.innerHTML = badge('DOWN');
      ui.actuatorDetail.textContent = 'GET /actuator/health failed';
      state.actuatorOk = false;
      throw err;
    }
  }

  async function loadOutboxStats() {
    try {
      const data = await fetchJson('/api/v1/admin/outbox/stats', { admin: true });
      ui.outboxPending.textContent = fmtNumber(data.pendingCount);
      ui.outboxPublished.textContent = fmtNumber(data.publishedCount);
      ui.outboxPoison.textContent = fmtNumber(data.poisonedCount);
      ui.adminSummary.textContent = `Admin token active — pending ${data.pendingCount}, poison ${data.poisonedCount}`;
      try { window.dispatchEvent(new CustomEvent('fl-outbox', { detail: { pendingCount: data.pendingCount, publishedCount: data.publishedCount, poisonedCount: data.poisonedCount } })); } catch (_) {}
      clearError(ui.healthError);
      return true;
     } catch (err) {
        if (err && err.offline) {
          ui.outboxPending.textContent = '\u2014';
          ui.outboxPublished.textContent = '\u2014';
          ui.outboxPoison.textContent = '\u2014';
          ui.adminSummary.textContent = 'Offline — no network';
          throw err;
        }
        const closed = adminClosedMessage(err);
      ui.outboxPending.textContent = '\u2014';
      ui.outboxPublished.textContent = '\u2014';
      ui.outboxPoison.textContent = '\u2014';
      try { window.dispatchEvent(new CustomEvent('fl-outbox', { detail: null })); } catch (_) {}
      if (err.status === 401 || err.status === 403) {
        ui.adminSummary.textContent = 'Admin key required to view outbox stats';
      } else if (closed) {
        ui.adminSummary.textContent = closed;
      }
      if (state.adminKey && !(err.status === 401 || err.status === 403)) {
        showError(ui.healthError, err);
      }
      if (err.status === 401 || err.status === 403) return false;
      throw err;
    }
  }

  function scorecardForSource(sourceId) {
    if (!Array.isArray(state.lastScorecards)) return null;
    return state.lastScorecards.find(s => s && Number(s.id) === Number(sourceId)) || null;
  }

  function scorecardCell(scorecard) {
    if (!scorecard || scorecard.grade == null) {
      return '<span class="badge unknown" title="Not yet graded">—</span>';
    }
    const score = scorecard.score == null ? '' : `score=${scorecard.score}`;
    const first = Array.isArray(scorecard.deductions) && scorecard.deductions.length
      ? scorecard.deductions[0]
      : null;
    const detail = first && first.detail ? String(first.detail) : 'no deductions';
    const tooltip = [score, detail].filter(Boolean).join(' — ');
    const grade = String(scorecard.grade).toUpperCase();
    let cls = 'unknown';
    if (grade === 'A') cls = 'up';
    else if (grade === 'B' || grade === 'C') cls = 'degraded';
    else if (grade === 'D' || grade === 'F') cls = 'down';
    return `<span class="badge ${cls}" title="${esc(tooltip)}">${esc(grade)}</span>`;
  }

  async function loadSources() {
    try {
      const [data, scorecards] = await Promise.all([
        fetchJson('/api/v1/sources/health'),
        fetchJson('/api/v1/sources/scorecard').catch(() => [])
      ]);
      const sources = Array.isArray(data.sources) ? data.sources : [];
      state.lastSources = sources;
      state.lastSourcesAggregate = data;
      state.lastScorecards = Array.isArray(scorecards) ? scorecards : [];
      const wrap = ui.sourcesBody.closest('.table-wrap');
      preserveScroll(wrap, () => {
        if (sources.length === 0) {
          ui.sourcesBody.innerHTML = '<tr><td colspan="8" class="empty">No sources registered.</td></tr>';
        } else {
          ui.sourcesBody.innerHTML = sources.map(s => {
            const diag = [];
            if (s.lastErrorClass) diag.push(`class=${s.lastErrorClass}`);
            if (s.lastError) diag.push(`error=${s.lastError}`);
            if (s.lastErrorAt) diag.push(`at=${s.lastErrorAt}`);
            const diagText = diag.length ? diag.join('\n') : '—';
            const backoff = [s.backoff ? 'active' : null, s.nextPollAt ? `next=${s.nextPollAt}` : null].filter(Boolean).join(', ');
            const scorecard = scorecardForSource(s.id);
            return `<tr data-source-id="${esc(s.id)}" style="cursor:pointer" title="Click to read this source">
              <td><div>${esc(s.name || ('Source ' + s.id))}</div><div class="detail mono">id=${esc(s.id)}</div></td>
              <td>${scorecardCell(scorecard)}</td>
              <td>${badge(s.state)}</td>
              <td>${fmtTime(s.lastSuccessAt)}<div class="detail">${s.secondsSinceLastSuccess == null ? '' : esc(s.secondsSinceLastSuccess + 's ago')}</div></td>
              <td class="mono">${esc(fmtNumber(s.consecutiveFailures))}</td>
              <td><div class="mono">${esc(backoff || 'none')}</div></td>
              <td><div class="mono">items=${esc(fmtNumber(s.skippedItemCount))}</div><div class="detail mono">occ=${esc(fmtNumber(s.skippedOccurrences))}</div></td>
              <td class="diagnostics">${esc(diagText)}</td>
            </tr>`;
          }).join('');
        }
      });
      const needing = sources.filter(s => s.state !== 'UP' && s.state !== 'DISABLED').length;
      const active = sources.filter(s => s.state !== 'DISABLED').length;
      ui.sourcesSummary.textContent = `${sources.length} sources — ${sources.length - needing} healthy — ${needing} need attention`;
      renderSourcePicker();
      renderChips();
      clearError(ui.sourcesError);
      const now = new Date();
      state.panel.sources.lastUpdated = now;
      state.panel.sources.hasData = true;
      if (sources.length === 0) {
        setPanelState('sources', 'empty', 'Empty — no sources');
      } else {
        setPanelState('sources', 'ready', `Last updated ${fmtClock(now)}`);
      }
      return true;
    } catch (err) {
      if (err && err.offline) {
        setPanelState('sources', 'offline', 'Offline — no network');
        showError(ui.sourcesError, err);
        throw err;
      }
      if (state.panel.sources.hasData) {
        setPanelState('sources', 'stale', `Last updated ${fmtClock(state.panel.sources.lastUpdated)} — refresh failed`);
        showError(ui.sourcesError, err);
      } else {
        ui.sourcesBody.innerHTML = '<tr><td colspan="8" class="empty">Failed to load sources.</td></tr>';
        setPanelState('sources', 'error', 'Error');
        showError(ui.sourcesError, err);
      }
      throw err;
    }
  }

  async function loadHealth(auto = false) {
    if (!auto) setPanelState('health', 'loading', 'Loading…');
    ui.healthUpdated.textContent = `Refreshing… ${fmtEastern(new Date())}`;
    const results = await Promise.allSettled([loadActuator(), loadOutboxStats(), loadSources()]);
    const failed = results.some(r => r.status === 'rejected');
    updateOverallStatus();
    if (failed) {
      if (state.panel.health.hasData) {
        setPanelState('health', 'stale', `Last updated ${fmtClock(state.panel.health.lastUpdated)} — refresh failed`);
        ui.healthUpdated.textContent = state.panel.health.lastUpdated
          ? `Last updated ${fmtClock(state.panel.health.lastUpdated)} — refresh failed`
          : 'Refresh failed';
      } else {
        setPanelState('health', 'error', 'Error');
        ui.healthUpdated.textContent = 'Refresh failed';
      }
    } else {
      const now = new Date();
      state.panel.health.lastUpdated = now;
      state.panel.health.hasData = true;
      setPanelState('health', 'ready', `Last updated ${fmtClock(now)}`);
      ui.healthUpdated.textContent = `Last updated ${fmtClock(now)}`;
    }
    return !failed;
  }

  function updateOverallStatus() {
    const actuatorOk = state.actuatorOk;
    const sources = state.lastSources;
    const aggregate = state.lastSourcesAggregate;
    try {
      window.dispatchEvent(new CustomEvent('fl-health', { detail: {
        offline: !!state.offline,
        actuatorOk: actuatorOk,
        total: sources ? sources.length : null,
        up: sources ? sources.filter(s => s.state === 'UP').length : null,
        needing: sources ? sources.filter(s => s.state !== 'UP' && s.state !== 'DISABLED').length : null,
        heartbeatStale: !!(aggregate && aggregate.heartbeatStale),
        lastCompletedPollCycle: aggregate ? (aggregate.lastCompletedPollCycle || null) : null
      } }));
    } catch (_) {}
  }

  function topBarHealthState() {
    let cls = 'loading';
    if (state.offline) {
      cls = 'degraded';
    } else if (state.actuatorOk === false) {
      cls = 'down';
    } else if (state.lastSources) {
      const total = (state.lastSources || []).length;
      if (total > 0) {
        const needing = (state.lastSources || []).filter(s => s.state !== 'UP' && s.state !== 'DISABLED').length;
        const heartbeatStale = !!(state.lastSourcesAggregate && state.lastSourcesAggregate.heartbeatStale);
        if (needing === 0 && !heartbeatStale) cls = 'up';
        else if (needing > 0) cls = 'down';
        else cls = 'degraded';
      } else {
        cls = 'degraded';
      }
    }
    if (cls === 'loading') return 'checking';
    if (cls === 'up') return 'up';
    if (cls === 'down') return 'down';
    return 'degraded';
  }

  function renderTopBarHealth() {
    if (!ui.topbarHealth) return;
    const cls = topBarHealthState();
    ui.topbarHealth.setAttribute('data-state', cls);
    const labels = {
      checking: 'Service health unknown (checking)',
      up: 'Service health up',
      degraded: 'Service health degraded',
      down: 'Service health down'
    };
    ui.topbarHealth.setAttribute('aria-label', labels[cls] || labels.checking);
  }

  function captureRestoreView() {
    const reader = el('view-reader');
    const ops = el('view-ops');
    if (reader && !reader.classList.contains('hidden')) return 'reader';
    if (ops && !ops.classList.contains('hidden')) return 'ops';
    return state.searchRestoreView || 'reader';
  }

  function setSearchViewVisible(show) {
    const reader = el('view-reader');
    const ops = el('view-ops');
    const results = el('search-results');
    if (!results) return;
    if (show) {
      if (reader) reader.classList.add('hidden');
      if (ops) ops.classList.add('hidden');
      results.classList.remove('hidden');
      return;
    }
    if (reader && !reader.classList.contains('hidden')) {
      if (ops) ops.classList.add('hidden');
    } else if (ops && !ops.classList.contains('hidden')) {
      if (reader) reader.classList.add('hidden');
    } else if (state.searchRestoreView === 'ops') {
      if (ops) ops.classList.remove('hidden');
      if (reader) reader.classList.add('hidden');
    } else {
      if (reader) reader.classList.remove('hidden');
      if (ops) ops.classList.add('hidden');
    }
    results.classList.add('hidden');
  }

  function globalSearchCategoryOf(item) {
    const src = (state.lastSources || []).find(s => Number(s.id) === Number(item && item.sourceId));
    if (!src) return 'News';
    const cat = state.categories ? state.categories[src.name] : undefined;
    if (cat === 'Jobs') return 'Jobs';
    if (cat === 'Sports') return 'Sports';
    return 'News';
  }

  function sourceNameForItem(item) {
    const src = (state.lastSources || []).find(s => Number(s.id) === Number(item && item.sourceId));
    if (src && src.name) return src.name;
    return 'Source ' + (item && item.sourceId);
  }

  function renderSearchResults(items, total, query) {
    if (!ui.searchBody) return;
    if (ui.searchCount) {
      ui.searchCount.textContent = total + (total === 1 ? ' result' : ' results') + (query ? ` for “${query}”` : '');
    }
    if (ui.searchError) {
      ui.searchError.textContent = '';
      ui.searchError.classList.add('hidden');
    }
    updateSaveSearchButton();
    if (!Array.isArray(items) || items.length === 0) {
      ui.searchBody.innerHTML = '<div class="empty">No matching items.</div>';
      return;
    }
    const newIdSet = state.lastNewItemIds;
    ui.searchBody.innerHTML = items.map(item => {
      const cat = globalSearchCategoryOf(item);
      const source = sourceNameForItem(item);
      const time = item.publishedAt || item.fetchedAt;
      const isNew = !!(newIdSet && item && item.id != null && newIdSet.has(Number(item.id)));
      const safeUrl = safeHttpUrl(item.link);
      let linkHtml;
      if (safeUrl) {
        linkHtml = `<a class="link mono" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">open</a>`;
      } else if (item.link) {
        linkHtml = `<span class="mono">${esc(item.link)} (not a link)</span>`;
      } else {
        linkHtml = '<span class="muted">—</span>';
      }
      return `<div class="search-result${isNew ? ' search-result-new' : ''}">
        <span class="search-cat search-cat-${cat}">${esc(cat)}</span>${isNew ? '<span class="search-new-badge">NEW</span>' : ''}
        <div class="search-result-main">
          <div class="search-result-title">${esc(item.title || '—')}</div>
          <div class="search-result-meta">${esc(source)} · ${fmtTime(time)}</div>
        </div>
        <div>${linkHtml}</div>
      </div>`;
    }).join('');
  }

  function showSearchError(err) {
    if (!ui.searchError) return;
    ui.searchError.textContent = (err && (err.message || err.detail || err.title)) || 'Search failed.';
    ui.searchError.classList.remove('hidden');
  }

  async function runGlobalSearch(query) {
    state.globalSearchQuery = query;
    const pinId = state.pendingSavedPinId || null;
    state.pendingSavedPinId = null;
    state.lastNewItemIds = null;
    if (state.globalSearchTimer) {
      clearTimeout(state.globalSearchTimer);
      state.globalSearchTimer = null;
    }
    state.searchRestoreView = captureRestoreView();
    setSearchViewVisible(true);
    updateSaveSearchButton();
    const params = new URLSearchParams();
    params.set('q', query);
    params.set('size', '100');
    try {
      if (!state.lastSources) {
        await loadSources().catch(() => {});
      }
      const data = await fetchJson('/api/v1/items?' + params.toString());
      const items = Array.isArray(data.items) ? data.items : [];
      const total = (data && data.total != null) ? data.total : items.length;
      state.lastSearchItems = items;
      if (pinId) {
        const pin = state.savedSearches.find(p => p.id === pinId);
        if (pin) {
          const { newItems } = computeNewMatches(items, pin);
          state.lastNewItemIds = new Set(newItems.map(i => Number(i.id)));
          renderSearchResults(items, total, query);
          markPinSeen(pin.id, items);
          return;
        }
      }
      renderSearchResults(items, total, query);
    } catch (err) {
      showSearchError(err);
    }
  }

  function clearGlobalSearch() {
    if (state.globalSearchTimer) {
      clearTimeout(state.globalSearchTimer);
      state.globalSearchTimer = null;
    }
    if (ui.globalSearch) ui.globalSearch.value = '';
    if (ui.searchCount) ui.searchCount.textContent = 'No query yet.';
    if (ui.searchBody) ui.searchBody.innerHTML = '';
    if (ui.searchError) {
      ui.searchError.textContent = '';
      ui.searchError.classList.add('hidden');
    }
    state.globalSearchQuery = null;
    state.lastSearchItems = [];
    state.lastNewItemIds = null;
    state.pendingSavedPinId = null;
    updateSaveSearchButton();
    setSearchViewVisible(false);
  }

  function capSeenIds(ids) {
    const out = [];
    const seen = new Set();
    for (const raw of (ids || [])) {
      const n = Number(raw);
      if (!Number.isFinite(n) || seen.has(n)) continue;
      seen.add(n);
      out.push(n);
      if (out.length >= SAVED_SEARCH_MAX_SEEN_IDS) break;
    }
    return out;
  }

  function normalizeSavedSearches(raw) {
    if (!Array.isArray(raw)) return [];
    const out = [];
    const seenQueries = new Set();
    for (const entry of raw) {
      if (!entry || typeof entry !== 'object') continue;
      const query = typeof entry.query === 'string' ? entry.query.trim() : '';
      if (!query) continue;
      const key = query.toLowerCase();
      if (seenQueries.has(key)) continue;
      seenQueries.add(key);
      out.push({
        id: (typeof entry.id === 'string' && entry.id) ? entry.id : ('ss_' + key),
        query,
        label: (typeof entry.label === 'string' && entry.label.trim()) ? entry.label.trim() : query,
        lastSeenAt: (typeof entry.lastSeenAt === 'string' && !Number.isNaN(Date.parse(entry.lastSeenAt))) ? entry.lastSeenAt : null,
        seenIds: capSeenIds(entry.seenIds),
      });
    }
    return out;
  }

  function persistSavedSearches() {
    writeLocal(SAVED_SEARCHES_KEY, state.savedSearches);
  }

  function maxItemTimestamp(items, fallbackIso) {
    let bestMs = fallbackIso ? Date.parse(fallbackIso) : NaN;
    for (const item of (items || [])) {
      const raw = item && (item.fetchedAt || item.publishedAt);
      const ms = raw ? Date.parse(raw) : NaN;
      if (!Number.isNaN(ms) && (Number.isNaN(bestMs) || ms > bestMs)) {
        bestMs = ms;
      }
    }
    return Number.isNaN(bestMs) ? new Date().toISOString() : new Date(bestMs).toISOString();
  }

  function isItemNewForPin(item, pin) {
    if (!item || item.id == null) return false;
    const id = Number(item.id);
    const seenSet = new Set((pin && pin.seenIds ? pin.seenIds : []).map(Number));
    if (seenSet.has(id)) return false;
    if (pin && pin.lastSeenAt && item.fetchedAt) {
      const itemMs = Date.parse(item.fetchedAt);
      const seenMs = Date.parse(pin.lastSeenAt);
      if (!Number.isNaN(itemMs) && !Number.isNaN(seenMs)) {
        return itemMs >= seenMs;
      }
    }
    return true;
  }

  function computeNewMatches(items, pin) {
    const list = Array.isArray(items) ? items : [];
    const newItems = list.filter(item => isItemNewForPin(item, pin));
    return { newItems, newCount: newItems.length };
  }

  function findSavedSearchByQuery(query) {
    const norm = (query || '').trim().toLowerCase();
    if (!norm) return null;
    return state.savedSearches.find(p => p.query.toLowerCase() === norm) || null;
  }

  function updateSaveSearchButton() {
    if (!ui.saveSearchBtn) return;
    const q = (state.globalSearchQuery || '').trim();
    if (!q) {
      ui.saveSearchBtn.disabled = true;
      ui.saveSearchBtn.textContent = 'Save this search';
      ui.saveSearchBtn.setAttribute('aria-pressed', 'false');
      return;
    }
    const existing = findSavedSearchByQuery(q);
    if (existing) {
      ui.saveSearchBtn.disabled = true;
      ui.saveSearchBtn.textContent = 'Saved';
      ui.saveSearchBtn.setAttribute('aria-pressed', 'true');
    } else {
      ui.saveSearchBtn.disabled = false;
      ui.saveSearchBtn.textContent = 'Save this search';
      ui.saveSearchBtn.setAttribute('aria-pressed', 'false');
    }
  }

  function saveCurrentSearch() {
    const q = (state.globalSearchQuery || '').trim();
    if (!q) return;
    if (findSavedSearchByQuery(q)) {
      updateSaveSearchButton();
      return;
    }
    const items = Array.isArray(state.lastSearchItems) ? state.lastSearchItems : [];
    const pin = {
      id: 'ss_' + Date.now() + '_' + Math.random().toString(36).slice(2, 6),
      query: q,
      label: q,
      lastSeenAt: maxItemTimestamp(items, new Date().toISOString()),
      seenIds: capSeenIds(items.map(i => Number(i.id))),
    };
    state.savedSearches.push(pin);
    state.savedSearchStatus[pin.id] = { state: 'zero', count: 0 };
    persistSavedSearches();
    renderSavedSearches();
    updateSaveSearchButton();
  }

  function markPinSeen(pinId, items) {
    const pin = state.savedSearches.find(p => p.id === pinId);
    if (!pin) return;
    const list = Array.isArray(items) ? items : [];
    pin.lastSeenAt = maxItemTimestamp(list, pin.lastSeenAt || new Date().toISOString());
    const newIds = list.map(i => Number(i && i.id)).filter(n => Number.isFinite(n));
    pin.seenIds = capSeenIds(newIds.concat(pin.seenIds || []));
    state.savedSearchStatus[pin.id] = { state: 'zero', count: 0 };
    persistSavedSearches();
    renderSavedSearches();
  }

  function removeSavedSearch(pinId) {
    const idx = state.savedSearches.findIndex(p => p.id === pinId);
    if (idx === -1) return;
    const removed = state.savedSearches.splice(idx, 1)[0];
    delete state.savedSearchStatus[pinId];
    persistSavedSearches();
    if (state.savedSearchUndo && state.savedSearchUndo.timer) {
      clearTimeout(state.savedSearchUndo.timer);
    }
    const timer = setTimeout(() => {
      state.savedSearchUndo = null;
      renderSavedSearches();
    }, 6000);
    state.savedSearchUndo = { pin: removed, index: idx, timer };
    renderSavedSearches();
    updateSaveSearchButton();
  }

  function undoRemoveSavedSearch() {
    if (!state.savedSearchUndo || !state.savedSearchUndo.pin) return;
    const { pin, index, timer } = state.savedSearchUndo;
    if (timer) clearTimeout(timer);
    state.savedSearchUndo = null;
    if (!findSavedSearchByQuery(pin.query)) {
      const insertAt = Math.min(Math.max(0, index), state.savedSearches.length);
      state.savedSearches.splice(insertAt, 0, pin);
      persistSavedSearches();
      checkSavedSearch(pin).catch(() => {});
    }
    renderSavedSearches();
    updateSaveSearchButton();
  }

  function badgePresentation(status) {
    if (!status || status.state === 'checking') {
      return { state: 'checking', text: '…', title: 'Checking for new matches' };
    }
    if (status.state === 'offline') {
      return { state: 'offline', text: 'offline', title: 'Offline — cannot check for new matches' };
    }
    if (status.state === 'error') {
      return { state: 'error', text: "couldn't check", title: "Couldn't check for new matches" };
    }
    if (status.state === 'new' && status.count > 0) {
      return { state: 'new', text: String(status.count), title: status.count + ' new since last visit' };
    }
    return { state: 'zero', text: '0', title: 'No new matches since last visit' };
  }

  function renderSavedSearches() {
    if (!ui.savedSearchesBar || !ui.savedSearchesChips) return;
    const hasPins = state.savedSearches.length > 0;
    const hasUndo = !!(state.savedSearchUndo && state.savedSearchUndo.pin);
    ui.savedSearchesBar.classList.toggle('hidden', !hasPins && !hasUndo);

    ui.savedSearchesChips.innerHTML = '';
    for (const pin of state.savedSearches) {
      const chip = document.createElement('div');
      chip.className = 'saved-pin';
      chip.setAttribute('role', 'listitem');
      chip.dataset.pinId = pin.id;

      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'saved-pin-btn';
      btn.dataset.pinId = pin.id;

      const labelEl = document.createElement('span');
      labelEl.className = 'saved-pin-label';
      labelEl.textContent = pin.label || pin.query;

      const pres = badgePresentation(state.savedSearchStatus[pin.id]);
      const badgeEl = document.createElement('span');
      badgeEl.className = 'saved-pin-badge';
      badgeEl.dataset.state = pres.state;
      badgeEl.textContent = pres.text;
      badgeEl.title = pres.title;

      btn.appendChild(labelEl);
      btn.appendChild(badgeEl);
      btn.addEventListener('click', () => openSavedSearch(pin.id));

      const removeBtn = document.createElement('button');
      removeBtn.type = 'button';
      removeBtn.className = 'saved-pin-remove';
      removeBtn.dataset.pinId = pin.id;
      removeBtn.setAttribute('aria-label', 'Remove saved search ' + (pin.label || pin.query));
      removeBtn.textContent = '×';
      removeBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        removeSavedSearch(pin.id);
      });

      chip.appendChild(btn);
      chip.appendChild(removeBtn);
      ui.savedSearchesChips.appendChild(chip);
    }

    if (ui.savedSearchesUndo) {
      if (hasUndo) {
        ui.savedSearchesUndo.classList.remove('hidden');
        ui.savedSearchesUndo.innerHTML = '';
        const msg = document.createElement('span');
        msg.textContent = `Removed “${state.savedSearchUndo.pin.label || state.savedSearchUndo.pin.query}”`;
        const undoBtn = document.createElement('button');
        undoBtn.type = 'button';
        undoBtn.className = 'saved-searches-undo-btn';
        undoBtn.textContent = 'Undo';
        undoBtn.addEventListener('click', undoRemoveSavedSearch);
        ui.savedSearchesUndo.appendChild(msg);
        ui.savedSearchesUndo.appendChild(undoBtn);
      } else {
        ui.savedSearchesUndo.classList.add('hidden');
        ui.savedSearchesUndo.innerHTML = '';
      }
    }
  }

  async function checkSavedSearch(pin) {
    if (!pin) return;
    if (!state.savedSearchStatus[pin.id]) {
      state.savedSearchStatus[pin.id] = { state: 'checking', count: 0 };
      renderSavedSearches();
    }
    const params = new URLSearchParams();
    params.set('q', pin.query);
    params.set('size', '100');
    if (pin.lastSeenAt) params.set('fetchedFrom', pin.lastSeenAt);
    try {
      const data = await fetchJson('/api/v1/items?' + params.toString());
      const items = Array.isArray(data.items) ? data.items : [];
      const { newCount } = computeNewMatches(items, pin);
      state.savedSearchStatus[pin.id] = { state: newCount > 0 ? 'new' : 'zero', count: newCount };
    } catch (err) {
      if ((err && err.offline) || (typeof navigator !== 'undefined' && navigator.onLine === false)) {
        state.savedSearchStatus[pin.id] = { state: 'offline', count: 0 };
      } else {
        state.savedSearchStatus[pin.id] = { state: 'error', count: 0 };
      }
    }
    renderSavedSearches();
  }

  async function checkAllSavedSearches() {
    if (!state.savedSearches.length) return;
    await Promise.all(state.savedSearches.map(pin => checkSavedSearch(pin)));
  }

  function openSavedSearch(pinId) {
    const pin = state.savedSearches.find(p => p.id === pinId);
    if (!pin) return;
    if (ui.globalSearch) ui.globalSearch.value = pin.query;
    state.pendingSavedPinId = pin.id;
    runGlobalSearch(pin.query).catch(() => {});
  }

  function initSavedSearches() {
    state.savedSearches = normalizeSavedSearches(readLocal(SAVED_SEARCHES_KEY, []));
    renderSavedSearches();
    if (ui.saveSearchBtn) {
      ui.saveSearchBtn.addEventListener('click', saveCurrentSearch);
    }
    if (typeof window !== 'undefined' && window.addEventListener) {
      window.addEventListener('offline', () => {
        for (const pin of state.savedSearches) {
          state.savedSearchStatus[pin.id] = { state: 'offline', count: 0 };
        }
        renderSavedSearches();
      });
      window.addEventListener('online', () => {
        checkAllSavedSearches().catch(() => {});
      });
    }
    checkAllSavedSearches().catch(() => {});
  }

  function initGlobalSearch() {
    if (ui.globalSearch) {
      ui.globalSearch.addEventListener('input', function () {
        const q = ui.globalSearch.value.trim();
        if (!q) {
          clearGlobalSearch();
          return;
        }
        if (state.globalSearchTimer) clearTimeout(state.globalSearchTimer);
        state.globalSearchTimer = setTimeout(function () {
          runGlobalSearch(q).catch(() => {});
        }, 250);
      });
      ui.globalSearch.addEventListener('keydown', function (e) {
        if (e.key !== 'Enter') return;
        if (state.globalSearchTimer) {
          clearTimeout(state.globalSearchTimer);
          state.globalSearchTimer = null;
        }
        const q = ui.globalSearch.value.trim();
        if (q) runGlobalSearch(q).catch(() => {});
      });
    }
    if (ui.globalSearchClear) ui.globalSearchClear.addEventListener('click', clearGlobalSearch);
    if (ui.searchClear) ui.searchClear.addEventListener('click', clearGlobalSearch);
    ['view-reader-btn', 'view-ops-btn'].forEach(function (id) {
      const btn = el(id);
      if (btn) btn.addEventListener('click', function () {
        if (state.globalSearchQuery) clearGlobalSearch();
      });
    });
  }

  function categoryOf(name) {
    return (state.categories && Object.prototype.hasOwnProperty.call(state.categories, name))
      ? state.categories[name] : 'Other';
  }

  function sourcesInCategory(cat) {
    const list = state.lastSources || [];
    return list.filter(s => categoryOf(s.name) === cat);
  }

  function categoryList() {
    const present = new Set((state.lastSources || []).map(s => categoryOf(s.name)));
    const cats = CATEGORY_ORDER.filter(c => c !== 'All' && present.has(c));
    for (const s of state.lastSources || []) {
      const c = categoryOf(s.name);
      if (c !== 'All' && cats.indexOf(c) === -1) cats.push(c);
    }
    return cats;
  }

  function isCategorySelected(cat) {
    if (cat === 'All') return state.selectedSourceIds.size === 0;
    const ids = sourcesInCategory(cat).map(s => Number(s.id));
    return ids.length > 0 && ids.every(id => state.selectedSourceIds.has(id)) && state.selectedSourceIds.size === ids.length;
  }

  function renderChips() {
    if (!ui.categoryChips) return;
    ui.categoryChips.innerHTML = '';
    const allChip = document.createElement('button');
    allChip.type = 'button';
    allChip.className = 'chip' + (state.selectedSourceIds.size === 0 ? ' active' : '');
    allChip.textContent = 'All';
    allChip.dataset.category = 'All';
    allChip.addEventListener('click', () => selectCategory('All'));
    ui.categoryChips.appendChild(allChip);
    for (const cat of categoryList()) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'chip' + (isCategorySelected(cat) ? ' active' : '');
      chip.textContent = cat;
      chip.dataset.category = cat;
      chip.addEventListener('click', () => selectCategory(cat));
      ui.categoryChips.appendChild(chip);
    }
  }

  function syncPicker() {
    if (!ui.filterSources) return;
    Array.from(ui.filterSources.options).forEach(opt => {
      opt.selected = state.selectedSourceIds.has(Number(opt.value));
    });
  }

  function renderSourcePicker() {
    if (!ui.filterSources) return;
    ui.filterSources.innerHTML = '';
    for (const cat of categoryList()) {
      const srcs = sourcesInCategory(cat);
      if (!srcs.length) continue;
      const og = document.createElement('optgroup');
      og.label = cat;
      for (const s of srcs) {
        const opt = document.createElement('option');
        opt.value = s.id;
        opt.textContent = s.name;
        opt.selected = state.selectedSourceIds.has(Number(s.id));
        og.appendChild(opt);
      }
      ui.filterSources.appendChild(og);
    }
  }

  function selectCategory(cat) {
    if (cat === 'All') {
      state.selectedSourceIds.clear();
    } else {
      state.selectedSourceIds = new Set(sourcesInCategory(cat).map(s => Number(s.id)));
    }
    syncPicker();
    renderChips();
    updateUrlFromState();
    state.itemsCursorStack = [];
    state.itemsCursor = null;
    loadItems(null, null);
  }

  function updateUrlFromState() {
    const params = new URLSearchParams(window.location.search);
    if (state.selectedSourceIds.size) params.set('sources', [...state.selectedSourceIds].join(','));
    else params.delete('sources');
    params.delete('source');
    const q = ui.filterQ.value.trim();
    if (q) params.set('q', q); else params.delete('q');
    const from = ui.filterFrom.value.trim();
    if (from) params.set('fetchedFrom', from); else params.delete('fetchedFrom');
    const to = ui.filterTo.value.trim();
    if (to) params.set('fetchedTo', to); else params.delete('fetchedTo');
    const size = ui.filterSize.value.trim();
    if (size) params.set('size', size); else params.delete('size');
    const newUrl = params.toString() ? ('?' + params.toString()) : window.location.pathname;
    history.replaceState(null, '', newUrl);
  }

  function restoreFromUrl() {
    const params = new URLSearchParams(window.location.search);
    if (params.has('q')) ui.filterQ.value = params.get('q');
    if (params.has('fetchedFrom')) ui.filterFrom.value = params.get('fetchedFrom');
    if (params.has('fetchedTo')) ui.filterTo.value = params.get('fetchedTo');
    if (params.has('size')) ui.filterSize.value = params.get('size');
    let ids = [];
    if (params.has('sources')) {
      ids = params.get('sources').split(',').map(x => Number(x.trim())).filter(n => !Number.isNaN(n));
    } else if (params.has('source')) {
      const n = Number(params.get('source'));
      if (!Number.isNaN(n)) ids = [n];
    }
    state.selectedSourceIds = new Set(ids);
    syncPicker();
    renderChips();
  }

  function loadCategories() {
    return fetch('/categories.json', { cache: 'no-store' })
      .then(res => res.json())
      .then(data => { state.categories = data || {}; })
      .catch(() => { state.categories = {}; });
  }

  function buildItemsQuery(cursor) {
    const params = new URLSearchParams();
    const q = ui.filterQ.value.trim();
    const from = ui.filterFrom.value.trim();
    const to = ui.filterTo.value.trim();
    const size = ui.filterSize.value.trim();
    if (state.selectedSourceIds.size) params.set('sources', [...state.selectedSourceIds].join(','));
    if (q) params.set('q', q);
    if (from && !q) params.set('fetchedFrom', from);
    if (to && !q) params.set('fetchedTo', to);
    if (size) params.set('size', size);
    if (cursor) params.set('cursor', cursor);
    if (q || state.topStories) params.set('sort', 'top');
    return params;
  }

  async function loadItems(cursor, pushStack, auto = false) {
    if (!auto) setPanelState('items', 'loading', 'Loading…');
    try {
      const params = buildItemsQuery(cursor);
      const url = '/api/v1/items?' + params.toString();
      const data = await fetchJson(url);
      const items = Array.isArray(data.items) ? data.items : [];
      const ranked = params.get('sort') === 'top';
      ui.itemsSummary.textContent = `${data.total} items total — showing ${items.length} — hasMore=${data.hasMore}` + (ranked ? ' — ranked by story size' : '');
      const wrap = ui.itemsBody.closest('.table-wrap');
      preserveScroll(wrap, () => {
        ui.itemsBody.innerHTML = items.length ? items.map(item => {
          const safeUrl = safeHttpUrl(item.link);
          const link = item.link
            ? (safeUrl
                ? `<a class="link mono" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">open</a>`
                : `<span class="mono">${esc(item.link)} (not a link)</span>`)
            : '<span class="muted">—</span>';
          return `<tr>
            <td class="mono">${esc(item.id)}</td>
            <td class="mono">${esc(item.sourceId)}</td>
            <td><div>${esc(item.title || '—')}</div><div class="detail">${esc((item.summary || '').slice(0, 140))}${(item.summary || '').length > 140 ? '…' : ''}</div></td>
            <td>${fmtTime(item.publishedAt)}</td>
            <td>${fmtTime(item.fetchedAt)}</td>
            <td>${link}</td>
            <td class="cluster-cell">
              ${item.clusterId != null && item.clusterSize != null
                ? `<button class="cluster-item-badge btn btn-secondary" data-cluster-id="${esc(item.clusterId)}" data-cluster-size="${esc(item.clusterSize)}" type="button">Same story · ${esc(item.clusterSize)} sources</button>`
                : '<span class="muted">—</span>'}
            </td>
          </tr>`;
        }).join('') : '<tr><td colspan="7" class="empty">No items matched the current filters.</td></tr>';
      });
      if (pushStack) state.itemsCursorStack.push(pushStack);
      state.itemsCursor = data.nextCursor || null;
      state.itemsLastQuery = { cursor: cursor || null };
      ui.itemsNext.disabled = !data.hasMore || !data.nextCursor;
      ui.itemsPrev.disabled = state.itemsCursorStack.length === 0;
      ui.itemsPageMeta.textContent = `Page depth ${state.itemsCursorStack.length + 1} — cursor ${cursor ? 'set' : 'start'} — nextCursor ${data.nextCursor ? 'available' : 'none'}`;
      clearError(ui.itemsError);
      const now = new Date();
      state.panel.items.lastUpdated = now;
      state.panel.items.hasData = true;
      if (items.length === 0) {
        setPanelState('items', 'empty', 'Empty — no items');
      } else {
        setPanelState('items', 'ready', `Last updated ${fmtClock(now)}`);
      }
    } catch (err) {
      if (err && err.offline) {
        setPanelState('items', 'offline', 'Offline — no network');
        showError(ui.itemsError, err);
      }
      if (state.panel.items.hasData) {
        setPanelState('items', 'stale', `Last updated ${fmtClock(state.panel.items.lastUpdated)} — refresh failed`);
        showError(ui.itemsError, err);
      } else {
        ui.itemsBody.innerHTML = '<tr><td colspan="6" class="empty">Query failed.</td></tr>';
        setPanelState('items', 'error', 'Error');
        showError(ui.itemsError, err);
      }
    }
  }

  function jobFilterOfSource(sourceName) {
    return JOB_FILTER_OF_SOURCE[sourceName] || null;
  }

  function jobSourceIdsForFilter(filter) {
    const ids = [];
    for (const s of state.lastSources || []) {
      if (s && s.name && jobFilterOfSource(s.name) === filter) {
        ids.push(Number(s.id));
      }
    }
    return ids;
  }

  function jobItemKey(item) {
    if (!item) return '';
    if (item.key) return String(item.key);
    if (item.guid) {
      return item.sourceId != null ? `guid:${item.sourceId}:${item.guid}` : `guid:${item.guid}`;
    }
    if (item.link) return `link:${item.link}`;
    if (item.id != null) return `id:${item.id}`;
    return '';
  }

  function getJobState(key) {
    if (!key) return null;
    const entry = state.jobTracker[key];
    return entry && entry.state ? entry.state : null;
  }

  function jobTrackerCounts() {
    let saved = 0;
    let applied = 0;
    let skip = 0;
    for (const entry of Object.values(state.jobTracker)) {
      if (!entry) continue;
      if (entry.state === 'saved') saved++;
      else if (entry.state === 'applied') applied++;
      else if (entry.state === 'skip') skip++;
    }
    return { saved, applied, skip };
  }

  function updateShowSkippedControl() {
    const counts = jobTrackerCounts();
    if (ui.jobsShowSkipped) {
      ui.jobsShowSkipped.checked = !!state.showSkippedJobs;
    }
    if (ui.jobsShowSkippedLabel) {
      ui.jobsShowSkippedLabel.textContent = counts.skip > 0 ? `Show skipped (${counts.skip})` : 'Show skipped';
    }
  }

  function setJobState(key, nextState, snapshot) {
    if (!key) return;
    const current = getJobState(key);
    if (current === nextState || !nextState) {
      delete state.jobTracker[key];
    } else {
      const snap = snapshot || {};
      state.jobTracker[key] = {
        key,
        state: nextState,
        title: snap.title || '—',
        source: snap.source || '—',
        link: snap.link || '',
        summary: snap.summary || '',
        publishedAt: snap.publishedAt || null,
        markedAt: new Date().toISOString(),
      };
    }
    writeLocal(JOB_TRACKER_KEY, state.jobTracker);
    renderJobsChips();
    updateShowSkippedControl();
  }

  function renderJobsChips() {
    if (!ui.jobsChips) return;
    ui.jobsChips.innerHTML = '';
    const counts = jobTrackerCounts();
    const filters = JOB_FILTERS.concat(JOB_STATE_FILTERS);
    for (const filter of filters) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'chip' + (state.selectedJobFilter === filter ? ' active' : '');
      if (filter === 'Saved') {
        chip.textContent = `Saved (${counts.saved})`;
      } else if (filter === 'Applied') {
        chip.textContent = `Applied (${counts.applied})`;
      } else {
        chip.textContent = filter;
      }
      chip.dataset.jobFilter = filter;
      chip.addEventListener('click', () => {
        state.selectedJobFilter = filter;
        renderJobsChips();
        loadJobs(false).catch(() => {});
      });
      ui.jobsChips.appendChild(chip);
    }
  }

  function isJobTrackerFilter(filter) {
    return filter === 'Saved' || filter === 'Applied';
  }

  function buildJobsQuery() {
    const params = new URLSearchParams();
    const filter = state.selectedJobFilter;
    if (filter && filter !== 'All' && !isJobTrackerFilter(filter)) {
      const ids = jobSourceIdsForFilter(filter);
      if (ids.length) {
        params.set('sources', ids.join(','));
      } else {
        params.set('category', 'Jobs');
      }
    } else {
      params.set('category', 'Jobs');
    }
    params.set('sort', 'recent');
    params.set('size', '100');
    const q = ui.jobsQ.value.trim();
    if (q) params.set('q', q);
    return params;
  }

  function renderJobRows(rows, emptyMessage, isTrackerView) {
    state.jobRowSnapshots.clear();
    const sourceNames = new Map((state.lastSources || []).map(s => [Number(s.id), s.name]));
    const wrap = ui.jobsBody.closest('.table-wrap');
    preserveScroll(wrap, () => {
      ui.jobsBody.innerHTML = rows.length ? rows.map(item => {
        const key = jobItemKey(item);
        const source = item.source || sourceNames.get(Number(item.sourceId)) || (item.sourceId != null ? ('Source ' + item.sourceId) : '—');
        const safeUrl = safeHttpUrl(item.link);
        const link = item.link
          ? (safeUrl
              ? `<a class="link mono" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">open</a>`
              : `<span class="mono">${esc(item.link)} (not a link)</span>`)
          : '<span class="muted">—</span>';
        const time = item.publishedAt || item.fetchedAt || item.markedAt;
        const jobState = getJobState(key);
        const badge = jobState
          ? `<span class="job-state-badge" data-job-state="${esc(jobState)}">${jobState === 'saved' ? 'Saved' : jobState === 'applied' ? 'Applied' : 'Skipped'}</span>`
          : '';
        const markedMeta = isTrackerView && item.markedAt
          ? `<div class="job-marked-meta">${jobState === 'applied' ? 'Applied' : 'Saved'} ${fmtTime(item.markedAt)}</div>`
          : '';
        const summaryText = (item.summary || '').slice(0, 140) + ((item.summary || '').length > 140 ? '…' : '');
        const detailHtml = summaryText ? `<div class="detail">${esc(summaryText)}</div>` : '';
        state.jobRowSnapshots.set(key, {
          title: item.title || '—',
          source,
          link: item.link || '',
          summary: item.summary || '',
          publishedAt: item.publishedAt || item.fetchedAt || null,
        });
        const rowClass = jobState === 'skip' ? ' class="job-row-skipped"' : '';
        return `<tr${rowClass}>
          <td><div>${esc(item.title || '—')}${badge}</div>${detailHtml}${markedMeta}</td>
          <td class="mono">${esc(source)}</td>
          <td>${fmtTime(time)}</td>
          <td><div class="job-actions" role="group" aria-label="Job tracking">
            <button type="button" class="job-action-btn${jobState === 'saved' ? ' active' : ''}" data-job-action="saved" data-job-key="${esc(key)}" aria-pressed="${jobState === 'saved' ? 'true' : 'false'}">Saved</button>
            <button type="button" class="job-action-btn${jobState === 'applied' ? ' active' : ''}" data-job-action="applied" data-job-key="${esc(key)}" aria-pressed="${jobState === 'applied' ? 'true' : 'false'}">Applied</button>
            <button type="button" class="job-action-btn${jobState === 'skip' ? ' active' : ''}" data-job-action="skip" data-job-key="${esc(key)}" aria-pressed="${jobState === 'skip' ? 'true' : 'false'}">Skip</button>
          </div></td>
          <td>${link}</td>
        </tr>`;
      }).join('') : `<tr><td colspan="5" class="empty">${esc(emptyMessage)}</td></tr>`;
    });
  }

  function renderTrackerJobsView() {
    const targetState = state.selectedJobFilter === 'Applied' ? 'applied' : 'saved';
    const qRaw = ui.jobsQ.value.trim();
    const q = qRaw.toLowerCase();
    const allInState = Object.values(state.jobTracker)
      .filter(entry => entry && entry.state === targetState)
      .sort((a, b) => String(b.markedAt || '').localeCompare(String(a.markedAt || '')));
    const filtered = q
      ? allInState.filter(entry => {
          const hay = `${entry.title || ''} ${entry.source || ''} ${entry.link || ''}`.toLowerCase();
          return hay.includes(q);
        })
      : allInState;
    const emptyMsg = allInState.length === 0
      ? `No ${targetState} job postings yet. Use ${state.selectedJobFilter} on any posting to track it here.`
      : `No ${targetState} job postings match “${qRaw}”.`;
    renderJobRows(filtered, emptyMsg, true);
    ui.jobsSummary.textContent = `${allInState.length} ${targetState} job postings` + (qRaw ? ` — showing ${filtered.length} matching “${qRaw}”` : '') + ' — newest marked first';
    ui.jobsPageMeta.textContent = 'Stored locally in this browser (persists even after postings expire from the feed).';
    clearError(ui.jobsError);
    const now = new Date();
    state.panel.jobs.lastUpdated = now;
    state.panel.jobs.hasData = true;
    if (filtered.length === 0) {
      setPanelState('jobs', 'empty', `Empty — no ${targetState} postings`);
    } else {
      setPanelState('jobs', 'ready', `Showing ${filtered.length} ${targetState}`);
    }
  }

  function renderFeedJobsView() {
    const items = state.lastJobsFeedItems || [];
    const visibleItems = state.showSkippedJobs
      ? items
      : items.filter(item => getJobState(jobItemKey(item)) !== 'skip');
    const skippedCount = items.length - visibleItems.length;
    const emptyMsg = items.length > 0 && skippedCount === items.length
      ? 'All matching job postings are skipped. Turn on "Show skipped" to view them.'
      : 'No job postings match the current filters.';
    renderJobRows(visibleItems, emptyMsg, false);
    const q = ui.jobsQ.value.trim();
    const filter = state.selectedJobFilter;
    ui.jobsSummary.textContent = `${state.lastJobsFeedTotal} job postings total — showing ${visibleItems.length}`
      + (skippedCount > 0 ? ` (${skippedCount} skipped hidden)` : '')
      + (q ? ` — matching “${q}”` : '')
      + (filter && filter !== 'All' ? ` — filter “${filter}”` : '')
      + ' — newest first';
    ui.jobsPageMeta.textContent = state.lastJobsFeedHasMore
      ? 'More postings exist; refine the search or filter to narrow the list.'
      : 'Showing the latest postings.';
    clearError(ui.jobsError);
    const now = new Date();
    state.panel.jobs.lastUpdated = now;
    state.panel.jobs.hasData = true;
    if (visibleItems.length === 0) {
      setPanelState('jobs', 'empty', 'Empty — no job postings');
    } else {
      setPanelState('jobs', 'ready', `Last updated ${fmtClock(now)}`);
    }
  }

  async function loadJobs(auto = false) {
    if (isJobTrackerFilter(state.selectedJobFilter)) {
      renderTrackerJobsView();
      return;
    }
    if (!auto) setPanelState('jobs', 'loading', 'Loading…');
    try {
      const data = await fetchJson('/api/v1/items?' + buildJobsQuery().toString());
      const items = Array.isArray(data.items) ? data.items : [];
      state.lastJobsFeedItems = items;
      state.lastJobsFeedTotal = data.total != null ? data.total : items.length;
      state.lastJobsFeedHasMore = !!data.hasMore;
      renderFeedJobsView();
    } catch (err) {
      if (err && err.offline) {
        setPanelState('jobs', 'offline', 'Offline — no network');
        showError(ui.jobsError, err);
      }
      if (state.panel.jobs.hasData) {
        setPanelState('jobs', 'stale', `Last updated ${fmtClock(state.panel.jobs.lastUpdated)} — refresh failed`);
        showError(ui.jobsError, err);
      } else {
        ui.jobsBody.innerHTML = '<tr><td colspan="5" class="empty">Query failed.</td></tr>';
        setPanelState('jobs', 'error', 'Error');
        showError(ui.jobsError, err);
      }
    }
  }

  function leagueOfSource(sourceName) {
    return SPORTS_LEAGUE_OF_SOURCE[sourceName] || null;
  }

  function sportsSourceIdsForLeague(league) {
    const ids = [];
    for (const s of state.lastSources || []) {
      if (s && s.name && leagueOfSource(s.name) === league) {
        ids.push(Number(s.id));
      }
    }
    return ids;
  }

  function allSportsSourceIds() {
    const ids = [];
    for (const s of state.lastSources || []) {
      if (s && s.name && leagueOfSource(s.name)) {
        ids.push(Number(s.id));
      }
    }
    return ids;
  }

  function buildSportsQuery() {
    const params = new URLSearchParams();
    params.set('sort', 'recent');
    params.set('size', '100');
    const league = state.selectedSportsLeague;
    const ids = (league && league !== 'All') ? sportsSourceIdsForLeague(league) : allSportsSourceIds();
    if (ids.length) {
      params.set('sources', ids.join(','));
    }
    const q = ui.sportsQ.value.trim();
    if (q) {
      params.set('q', q);
    }
    return params;
  }

  function renderSportsChips() {
    if (!ui.sportsChips) return;
    ui.sportsChips.innerHTML = '';
    for (const league of SPORTS_LEAGUES) {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'chip' + (state.selectedSportsLeague === league ? ' active' : '');
      chip.textContent = league;
      chip.dataset.league = league;
      chip.addEventListener('click', () => {
        state.selectedSportsLeague = league;
        renderSportsChips();
        loadSports(false).catch(() => {});
      });
      ui.sportsChips.appendChild(chip);
    }
  }

  async function loadSports(auto = false) {
    if (!auto) setPanelState('sports', 'loading', 'Loading…');
    try {
      const data = await fetchJson('/api/v1/items?' + buildSportsQuery().toString());
      const items = Array.isArray(data.items) ? data.items : [];
      const leagueOf = new Map((state.lastSources || []).map(s => [Number(s.id), leagueOfSource(s.name)]));
      const wrap = ui.sportsBody.closest('.table-wrap');
      preserveScroll(wrap, () => {
        ui.sportsBody.innerHTML = items.length ? items.map(item => {
          const safeUrl = safeHttpUrl(item.link);
          const link = item.link
            ? (safeUrl
                ? `<a class="link mono" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">open</a>`
                : `<span class="mono">${esc(item.link)} (not a link)</span>`)
            : '<span class="muted">—</span>';
          const source = (state.lastSources || []).find(s => Number(s.id) === Number(item.sourceId));
          const sourceName = source ? esc(source.name) : ('Source ' + item.sourceId);
          const league = leagueOf.get(Number(item.sourceId)) || '—';
          const time = item.publishedAt || item.fetchedAt;
          return `<tr>
            <td><div>${esc(item.title || '—')}</div><div class="detail">${esc((item.summary || '').slice(0, 140))}${(item.summary || '').length > 140 ? '…' : ''}</div></td>
            <td class="mono">${esc(league)}</td>
            <td class="mono">${sourceName}</td>
            <td>${fmtTime(time)}</td>
            <td>${link}</td>
          </tr>`;
        }).join('') : '<tr><td colspan="5" class="empty">No sports headlines match the current filters.</td></tr>';
      });
      const q = ui.sportsQ.value.trim();
      const league = state.selectedSportsLeague;
      ui.sportsSummary.textContent = `${data.total} sports headlines total — showing ${items.length}` + (q ? ` — matching “${q}”` : '') + (league && league !== 'All' ? ` — league “${league}”` : '') + ' — newest first';
      ui.sportsPageMeta.textContent = data.hasMore ? 'More headlines exist; refine the search or league to narrow the list.' : 'Showing the latest headlines.';
      clearError(ui.sportsError);
      const now = new Date();
      state.panel.sports.lastUpdated = now;
      state.panel.sports.hasData = true;
      if (items.length === 0) {
        setPanelState('sports', 'empty', 'Empty — no sports headlines');
      } else {
        setPanelState('sports', 'ready', `Last updated ${fmtClock(now)}`);
      }
    } catch (err) {
      if (err && err.offline) {
        setPanelState('sports', 'offline', 'Offline — no network');
        showError(ui.sportsError, err);
      }
      if (state.panel.sports.hasData) {
        setPanelState('sports', 'stale', `Last updated ${fmtClock(state.panel.sports.lastUpdated)} — refresh failed`);
        showError(ui.sportsError, err);
      } else {
        ui.sportsBody.innerHTML = '<tr><td colspan="5" class="empty">Query failed.</td></tr>';
        setPanelState('sports', 'error', 'Error');
        showError(ui.sportsError, err);
      }
    }
  }

  function fmtTemp(value) {
    if (value == null) return '';
    const n = Number(value);
    if (!Number.isFinite(n)) return '';
    return Number.isInteger(n) ? String(n) : n.toFixed(1);
  }

  const LOCAL_AREAS = [
    { id: 'ottawa', label: 'Ottawa' },
    { id: 'gatineau', label: 'Gatineau' },
    { id: 'kingston', label: 'Kingston' },
    { id: 'cornwall', label: 'Cornwall' },
  ];

  function syncWeatherTabsUi() {
    document.querySelectorAll('.weather-tab[data-weather-tab]').forEach(btn => {
      const active = btn.dataset.weatherTab === state.weatherTab;
      btn.classList.toggle('active', active);
      btn.setAttribute('aria-selected', active ? 'true' : 'false');
    });
  }

  function renderRadarHtml(radar) {
    if (!radar) return '';
    if (!radar.available) {
      return `<div class="weather-radar-card">
        <div class="weather-radar-head">
          <div class="weather-day-label">Radar — ${esc(radar.location || '')}</div>
          <span class="weather-radar-ts">Radar unavailable</span>
        </div>
        <div class="empty">${esc(radar.error || 'Radar frame unavailable.')}</div>
        <div class="weather-attribution">${esc(radar.attribution || '')}</div>
      </div>`;
    }
    const tsLabel = radar.timestampTor ? `radar as of ${esc(radar.timestampTor)}` : 'radar time unknown';
    const staleTag = radar.stale ? ' (stale)' : '';
    const imgSrc = `${esc(radar.imageUrl)}&t=${encodeURIComponent(radar.timestampIso || '')}`;
    return `<div class="weather-radar-card">
      <div class="weather-radar-head">
        <div class="weather-day-label">Radar — ${esc(radar.location || '')} (${esc(radar.station || '')})</div>
        <span class="weather-radar-ts">${tsLabel}${staleTag}</span>
      </div>
      <img class="weather-radar-img" src="${imgSrc}" alt="ECCC radar for ${esc(radar.location || '')}" loading="lazy">
      <div class="weather-attribution">${esc(radar.attribution || '')}</div>
    </div>`;
  }

  function renderForecastDetailHtml(data, radar) {
    const alerts = Array.isArray(data.alerts) ? data.alerts : [];
    const days = Array.isArray(data.nextDays) ? data.nextDays : [];
    const current = data.current && typeof data.current === 'object' ? data.current : null;
    const today = data.today && typeof data.today === 'object' ? data.today : null;

    const alertsHtml = alerts.length
      ? '<div class="weather-alert">' + alerts.map(a => {
          const summary = a && a.summary ? ` — ${esc(a.summary)}` : '';
          return `<strong>${esc(a && a.title ? a.title : 'Alert')}</strong>${esc(summary)}`;
        }).join('') + '</div>'
      : '';

    const currentHtml = current
      ? `<div class="weather-card weather-current">
           <div class="weather-day-label">${esc(data.location || data.name || '')}</div>
           <div class="weather-condition">${esc(current.condition)}</div>
           <div class="weather-temp">${fmtTemp(current.temperatureC)}°C</div>
           <div class="weather-observed">${esc(current.observedAt || '')}</div>
           ${(current.wind || current.humidity)
             ? `<div class="weather-details">${esc(current.wind || '')}${current.wind && current.humidity ? ' • ' : ''}${esc(current.humidity || '')}</div>`
             : ''}
         </div>`
      : '<div class="weather-card"><div class="empty">No current conditions available.</div></div>';

    const todayHtml = today
      ? `<div class="weather-card weather-today">
           <div class="weather-day-label">Today — ${esc(today.day)}</div>
           <div class="weather-temps">
             ${today.highC != null ? `<span class="weather-high">High ${fmtTemp(today.highC)}°C</span>` : ''}
             ${today.lowC != null ? `<span class="weather-low">Low ${fmtTemp(today.lowC)}°C</span>` : ''}
           </div>
           ${today.condition ? `<div class="weather-condition">${esc(today.condition)}</div>` : ''}
           ${today.popPercent != null ? `<div class="weather-pop">Chance of precipitation: ${today.popPercent}%</div>` : ''}
         </div>`
      : '';

    const daysHtml = days.length
      ? `<div class="weather-days" role="region" aria-label="Forecast">${days.map(d => {
          const pop = d.popPercent != null ? `<div class="weather-pop">${d.popPercent}%</div>` : '';
          return `<div class="weather-day">
            <div class="weather-day-label">${esc(d.day)}</div>
            ${d.highC != null ? `<div class="weather-high">High ${fmtTemp(d.highC)}°C</div>` : ''}
            ${d.lowC != null ? `<div class="weather-low">Low ${fmtTemp(d.lowC)}°C</div>` : ''}
            ${d.condition ? `<div class="weather-condition">${esc(d.condition)}</div>` : ''}
            ${pop}
          </div>`;
        }).join('')}</div>`
      : '';

    return alertsHtml + currentHtml + todayHtml + daysHtml + renderRadarHtml(radar);
  }

  function renderWeather(data, radar) {
    const switcherHtml = `<div class="weather-area-bar" role="group" aria-label="Local area">${
      LOCAL_AREAS.map(a => {
        const active = a.id === state.weatherLocalArea ? ' active' : '';
        return `<button type="button" class="weather-area-btn${active}" data-local-area="${a.id}">${esc(a.label)}</button>`;
      }).join('')
    }</div>`;

    ui.weatherBody.innerHTML = switcherHtml + renderForecastDetailHtml(data, radar);
    ui.weatherBody.querySelectorAll('.weather-area-btn[data-local-area]').forEach(btn => {
      btn.addEventListener('click', () => {
        const area = btn.dataset.localArea;
        if (!area || area === state.weatherLocalArea) return;
        state.weatherLocalArea = area;
        try { localStorage.setItem('feedline.weather.localArea', area); } catch (_) {}
        loadWeather(false).catch(() => {});
      });
    });

    if (data.error) {
      showError(ui.weatherError, { title: 'Weather', detail: String(data.error) });
    } else {
      clearError(ui.weatherError);
    }
    ui.weatherUpdated.textContent = data.updatedAt ? `Updated ${data.updatedAt}` : 'Not updated';
  }

  function renderWeatherTier(tierData, selectedRadar) {
    const tier = tierData.tier;
    const areas = Array.isArray(tierData.areas) ? tierData.areas : [];
    const selectedId = state.weatherSelectedCity[tier] || (areas[0] && areas[0].id);
    const selected = areas.find(a => a.id === selectedId) || areas[0] || null;

    const gridHtml = `<div class="weather-grid" role="list" aria-label="${esc(tier)} cities">${
      areas.map(a => {
        const active = selected && a.id === selected.id ? ' active' : '';
        const temp = a.current ? `${fmtTemp(a.current.temperatureC)}°C` : '—';
        const cond = a.current ? esc(a.current.condition) : (a.stale ? 'Unavailable' : '—');
        const hi = a.today && a.today.highC != null ? `H ${fmtTemp(a.today.highC)}°` : '';
        const lo = a.today && a.today.lowC != null ? `L ${fmtTemp(a.today.lowC)}°` : '';
        const alertBadge = a.alertCount > 0
          ? `<span class="weather-alert-badge">${a.alertCount} alert${a.alertCount > 1 ? 's' : ''}</span>`
          : '';
        return `<button type="button" class="weather-city-card${active}" role="listitem" data-city-id="${esc(a.id)}">
          <div class="weather-city-head">
            <span class="weather-city-name">${esc(a.name)}, ${esc(a.region)}</span>
            ${alertBadge}
          </div>
          <div class="weather-city-temp">${temp}</div>
          <div class="weather-city-cond">${cond}</div>
          ${(hi || lo) ? `<div class="weather-city-range"><span>${hi}</span><span>${lo}</span></div>` : ''}
        </button>`;
      }).join('')
    }</div>`;

    const detailHtml = selected
      ? renderForecastDetailHtml({
          location: `${selected.name}, ${selected.region}`,
          current: selected.current,
          today: selected.today,
          nextDays: selected.nextDays,
          alerts: selected.alerts,
        }, tier === 'national' ? selectedRadar : null)
      : '<div class="empty">No cities available.</div>';

    const scopeHtml = `<div class="weather-attribution">${esc(tierData.attribution || '')}${
      tier === 'world' && tierData.radarScope ? ` • ${esc(tierData.radarScope)}` : ''
    }</div>`;

    ui.weatherBody.innerHTML = gridHtml + detailHtml + scopeHtml;
    ui.weatherBody.querySelectorAll('.weather-city-card[data-city-id]').forEach(btn => {
      btn.addEventListener('click', async () => {
        const cityId = btn.dataset.cityId;
        if (!cityId) return;
        state.weatherSelectedCity[tier] = cityId;
        let radar = null;
        if (tier === 'national') {
          try { radar = await fetchJson(`/api/v1/weather/radar?area=${encodeURIComponent(cityId)}`); } catch (_) {}
        }
        renderWeatherTier(tierData, radar);
      });
    });

    const anyStale = areas.some(a => a.stale);
    const firstErr = areas.find(a => a.error);
    if (firstErr && firstErr.error) {
      showError(ui.weatherError, { title: 'Weather', detail: String(firstErr.error) });
    } else {
      clearError(ui.weatherError);
    }
    const upd = selected && selected.updatedAt ? selected.updatedAt : null;
    ui.weatherUpdated.textContent = upd ? `Updated ${upd}` : 'Loaded';
    return anyStale;
  }

  async function loadWeather(auto = false) {
    if (!ui.weatherBody) return;
    syncWeatherTabsUi();
    if (!auto) setPanelState('weather', 'loading', 'Loading…');
    try {
      if (state.weatherTab === 'local') {
        const area = state.weatherLocalArea || 'ottawa';
        const [data, radar] = await Promise.all([
          area === 'ottawa'
            ? fetchJson('/api/v1/weather')
            : fetchJson(`/api/v1/weather?area=${encodeURIComponent(area)}`),
          fetchJson(`/api/v1/weather/radar?area=${encodeURIComponent(area)}`).catch(() => null),
        ]);
        renderWeather(data, radar);
        state.panel.weather.lastUpdated = new Date();
        state.panel.weather.hasData = true;
        if (data.stale) {
          setPanelState('weather', 'stale', `Stale — ${data.updatedAt ? `updated ${data.updatedAt}` : 'no fresh data'}`);
        } else {
          setPanelState('weather', 'ready', `Updated ${data.updatedAt || ''}`);
        }
      } else {
        const tier = state.weatherTab;
        const tierData = await fetchJson(`/api/v1/weather/tier?tier=${encodeURIComponent(tier)}`);
        state.weatherTierCache[tier] = tierData;
        const selectedId = state.weatherSelectedCity[tier]
          || (tierData.areas && tierData.areas[0] && tierData.areas[0].id);
        let radar = null;
        if (tier === 'national' && selectedId) {
          radar = await fetchJson(`/api/v1/weather/radar?area=${encodeURIComponent(selectedId)}`).catch(() => null);
        }
        const anyStale = renderWeatherTier(tierData, radar);
        state.panel.weather.lastUpdated = new Date();
        state.panel.weather.hasData = true;
        setPanelState('weather', anyStale ? 'stale' : 'ready', anyStale ? 'Partial / stale' : 'Ready');
      }
    } catch (err) {
      if (err && err.offline) {
        setPanelState('weather', 'offline', 'Offline — no network');
        showError(ui.weatherError, err);
      }
      if (state.panel.weather.hasData) {
        setPanelState('weather', 'stale', 'Stale — refresh failed');
        showError(ui.weatherError, err);
      } else {
        ui.weatherBody.innerHTML = '<div class="empty">Weather unavailable.</div>';
        setPanelState('weather', 'error', 'Error');
        showError(ui.weatherError, err);
      }
    }
  }

  async function loadClusters(auto = false) {
    if (!auto) setPanelState('clusters', 'loading', 'Loading…');
    try {
      const data = await fetchJson('/api/v1/clusters?sinceHours=48&sort=recent');
      const clusters = Array.isArray(data) ? data : [];
      state.lastClusters.clusters = clusters;
      state.clusterSort.clusters = null;
      renderClusterTable('clusters', clusters, ui.clustersBody, ui.clustersState, ui.clustersSummary, ui.clustersError, false);
      return true;
    } catch (err) {
      if (err && err.offline) {
        setPanelState('clusters', 'offline', 'Offline — no network');
        showError(ui.clustersError, err);
        throw err;
      }
      if (state.panel.clusters.hasData) {
        setPanelState('clusters', 'stale', `Last updated ${fmtClock(state.panel.clusters.lastUpdated)} — refresh failed`);
        showError(ui.clustersError, err);
      } else {
        ui.clustersBody.innerHTML = '<tr><td colspan="5" class="empty">Failed to load clusters.</td></tr>';
        setPanelState('clusters', 'error', 'Error');
        showError(ui.clustersError, err);
      }
      throw err;
    }
  }

  async function loadImportance(auto = false) {
    if (!auto) setPanelState('importance', 'loading', 'Loading…');
    try {
      const data = await fetchJson('/api/v1/clusters?sinceHours=48&sort=importance');
      const clusters = Array.isArray(data) ? data : [];
      state.lastClusters.importance = clusters;
      state.clusterSort.importance = null;
      renderClusterTable('importance', clusters, ui.importanceBody, ui.importanceState, ui.importanceSummary, ui.importanceError, true);
      return true;
    } catch (err) {
      if (err && err.offline) {
        setPanelState('importance', 'offline', 'Offline — no network');
        showError(ui.importanceError, err);
        throw err;
      }
      if (state.panel.importance.hasData) {
        setPanelState('importance', 'stale', `Last updated ${fmtClock(state.panel.importance.lastUpdated)} — refresh failed`);
        showError(ui.importanceError, err);
      } else {
        ui.importanceBody.innerHTML = '<tr><td colspan="6" class="empty">Failed to load clusters.</td></tr>';
        setPanelState('importance', 'error', 'Error');
        showError(ui.importanceError, err);
      }
      throw err;
    }
  }

  // Shared renderer for the two cluster tables (Top Stories / importance).
  // `panel` keys state.clusterSort / state.lastClusters / state.panel. `hasScore` renders the
  // Score cell (importance panel only). Default server order is preserved until a header is clicked.
  function renderClusterTable(panel, clusters, tbody, stateEl, summaryEl, errorEl, hasScore) {
    const wrap = tbody.closest('.table-wrap');
    const sort = state.clusterSort[panel];
    const ordered = sort == null ? clusters : sortClusters([...clusters], sort.field, sort.dir);
    const spanCount = hasScore ? 6 : 5;
    preserveScroll(wrap, () => {
      tbody.innerHTML = '';
      if (ordered.length === 0) {
        tbody.innerHTML = `<tr><td colspan="${spanCount}" class="empty">No clusters in the last 48 hours.</td></tr>`;
      } else {
        tbody.innerHTML = ordered.map(c => {
          const more = Math.max(0, (c.sourceNames || []).length - 4);
          const shown = (c.sourceNames || []).slice(0, 4);
          const sources = shown.map(n => esc(n)).join(', ') + (more > 0 ? ` +${more} more` : '');
          const scoreCell = hasScore
            ? `<td class="mono">${esc(fmtNumber(c.importanceScore))}</td>`
            : '';
          return `<tr data-cluster-id="${esc(c.id)}">
            <td><div>${esc(c.representativeTitle || '—')}</div></td>
            ${scoreCell}
            <td class="mono">${esc(fmtNumber(c.memberCount))} reports</td>
            <td>${sources}</td>
            <td>${fmtTime(c.lastSeenAt)}</td>
            <td><button class="cluster-toggle" data-cluster-id="${esc(c.id)}" type="button">Show members</button></td>
          </tr>`;
        }).join('');
      }
    });
    tbody.querySelectorAll('.cluster-toggle').forEach(btn => {
      btn.addEventListener('click', () => toggleCluster(btn.getAttribute('data-cluster-id'), tbody));
    });
    // re-expand a previously expanded cluster if it is still present
    if (state.expandedCluster != null && ordered.some(c => c.id != null && c.id.toString() === String(state.expandedCluster))) {
      const c = ordered.find(x => x.id != null && x.id.toString() === String(state.expandedCluster));
      toggleCluster(String(c.id), tbody);
    }
    clearError(errorEl);
    const now = new Date();
    state.panel[panel].lastUpdated = now;
    state.panel[panel].hasData = true;
    if (ordered.length === 0) {
      setPanelState(panel, 'empty', 'Empty — no clusters');
    } else {
      setPanelState(panel, 'ready', `Last updated ${fmtClock(now)} — ${ordered.length} clusters`);
    }
    const sortName = panel === 'importance' ? 'importance' : 'recent';
    if (summaryEl) summaryEl.textContent = `GET /api/v1/clusters?sinceHours=48&sort=${sortName}`;
  }

  function defaultSortDir(field) {
    if (field === 'memberCount' || field === 'sourceCount' || field === 'importanceScore') return 'desc';
    if (field === 'title') return 'asc';
    return 'desc';
  }

  function clusterValue(c, field) {
    switch (field) {
      case 'title': return String(c == null ? '' : c.representativeTitle || '');
      case 'memberCount': return Number(c == null ? 0 : c.memberCount) || 0;
      case 'sourceCount': return Number((c == null || c.sourceNames == null ? [] : c.sourceNames).length);
      case 'lastSeenAt': return c == null || c.lastSeenAt == null ? NaN : new Date(c.lastSeenAt).getTime();
      case 'importanceScore': return Number(c == null ? 0 : c.importanceScore) || 0;
      default: return 0;
    }
  }

  function sortClusters(clusters, field, dir) {
    clusters.sort((a, b) => {
      const av = clusterValue(a, field);
      const bv = clusterValue(b, field);
      let cmp;
      if (field === 'title') {
        cmp = String(av).localeCompare(String(bv));
      } else if (Number.isFinite(av) && Number.isFinite(bv)) {
        cmp = av - bv;
      } else {
        cmp = 0;
      }
      return dir === 'desc' ? -cmp : cmp;
    });
    return clusters;
  }

  function updateSortArrows() {
    ['clusters', 'importance'].forEach(panel => {
      const sort = state.clusterSort[panel];
      const tbody = panel === 'clusters' ? ui.clustersBody : ui.importanceBody;
      const table = tbody.closest('table');
      if (!table) return;
      table.querySelectorAll('th.sortable').forEach(th => {
        const arrow = th.querySelector('.sort-arrow');
        const field = th.dataset.sort;
        if (!arrow) return;
        if (sort && sort.field === field) {
          arrow.textContent = sort.dir === 'asc' ? '\u25B2' : '\u25BC';
          th.setAttribute('aria-sort', sort.dir === 'asc' ? 'ascending' : 'descending');
        } else {
          arrow.textContent = '';
          th.removeAttribute('aria-sort');
        }
      });
    });
  }

  function onSortableHeaderClick(e) {
    const th = e.target && typeof e.target.closest === 'function' ? e.target.closest('th.sortable') : null;
    if (!th) return;
    const panel = th.closest('[data-panel]')?.dataset.panel;
    const field = th.dataset.sort;
    if (!panel || !field || !['clusters', 'importance'].includes(panel)) return;
    e.preventDefault();
    const cur = state.clusterSort[panel];
    const dir = (cur && cur.field === field) ? (cur.dir === 'asc' ? 'desc' : 'asc') : defaultSortDir(field);
    state.clusterSort[panel] = { field, dir };
    const clusters = state.lastClusters[panel] || [];
    const tbody = panel === 'clusters' ? ui.clustersBody : ui.importanceBody;
    const stateEl = panel === 'clusters' ? ui.clustersState : ui.importanceState;
    const summaryEl = panel === 'clusters' ? ui.clustersSummary : ui.importanceSummary;
    const errorEl = panel === 'clusters' ? ui.clustersError : ui.importanceError;
    const hasScore = panel === 'importance';
    const sorted = sortClusters([...clusters], field, dir);
    renderClusterTable(panel, sorted, tbody, stateEl, summaryEl, errorEl, hasScore);
    state.lastClusters[panel] = sorted;
    updateSortArrows();
  }

  function applyDensity() {
    document.body.classList.toggle('density-compact', state.density === 'compact');
    var btn = ui.densityBtn;
    if (btn) {
      btn.textContent = state.density === 'compact' ? 'Density: compact' : 'Density: comfortable';
      btn.setAttribute('aria-pressed', state.density === 'compact');
    }
  }

  function toggleDensity() {
    state.density = state.density === 'compact' ? 'comfortable' : 'compact';
    writeLocal('fl_density', state.density);
    applyDensity();
  }

  function applyMute() {
    document.body.classList.toggle('alerts-muted', state.muted);
    var btn = ui.muteBtn;
    if (btn) {
      btn.setAttribute('aria-pressed', state.muted);
      btn.textContent = state.muted ? 'Unmute alerts' : 'Mute alerts';
    }
  }

  function toggleMute() {
    state.muted = !state.muted;
    writeLocal('fl_muted', state.muted);
    applyMute();
  }

  function togglePause() {
    setAutoRefresh(!state.autoRefresh);
    var btn = ui.pauseBtn;
    if (btn) {
      btn.textContent = state.autoRefresh ? 'Pause auto-refresh' : 'Resume auto-refresh';
    }
  }

  function toggleStreams() {
    state.streamsOn = !state.streamsOn;
    writeLocal('fl_streams', state.streamsOn);
    var strip = document.getElementById('status-strip');
    var btn = ui.streamsBtn;
    if (strip) strip.style.display = state.streamsOn ? '' : 'none';
    if (btn) {
      btn.setAttribute('aria-pressed', state.streamsOn);
      btn.textContent = state.streamsOn ? 'Status stream: on' : 'Status stream: off';
    }
  }

  function showKeyboardHelp() {
    var help = document.getElementById('keyboard-help');
    if (!help) {
      help = document.createElement('div');
      help.id = 'keyboard-help';
      help.role = 'dialog';
      help.ariaLabel = 'Keyboard shortcuts';
      help.style.cssText = 'position:fixed;top:10px;left:10px;right:10px;max-width:520px;z-index:50;background:#121b24;border:1px solid var(--line-strong);border-radius:12px;padding:14px 16px;box-shadow:var(--shadow);';
      help.innerHTML = '<div style="font-size:11px;color:var(--muted);text-transform:uppercase;letter-spacing:0.12em;margin-bottom:8px;">Keyboard shortcuts</div>' +
        '<div style="font-size:13px;line-height:1.7;">' +
        '<b>?</b> Show this help &middot; <b>r</b> Refresh now &middot; <b>p</b> Pause/Resume auto-refresh<br>' +
        '<b>m</b> Mute/Unmute alerts (this tab only) &middot; <b>d</b> Toggle density<br>' +
        '<b>s</b> Show/Hide status stream &middot; <b>Escape</b> Close help or expansions' +
        '</div>' +
        '<button id="keyboard-help-close" class="btn btn-secondary" type="button" style="margin-top:10px;">Close</button>';
      document.body.appendChild(help);
      document.getElementById('keyboard-help-close').addEventListener('click', hideKeyboardHelp);
    }
    help.style.display = '';
  }

  function hideKeyboardHelp() {
    var help = document.getElementById('keyboard-help');
    if (help) help.style.display = 'none';
  }

  function onKeydown(e) {
    if (e.key === '?') {
      if (document.getElementById('keyboard-help') && document.getElementById('keyboard-help').style.display !== 'none') {
        hideKeyboardHelp();
      } else {
        showKeyboardHelp();
      }
      return;
    }
    var help = document.getElementById('keyboard-help');
    if (help && help.style.display !== 'none') {
      if (e.key === 'Escape') { hideKeyboardHelp(); return; }
      return;
    }
    if (e.key === 'Escape') {
      collapseActiveExpansion();
      return;
    }
    var ch = e.key.toLowerCase();
    if (ch === 'r') { e.preventDefault(); ui.refreshAll.click(); return; }
    if (ch === 'p') { e.preventDefault(); togglePause(); return; }
    if (ch === 'm') { e.preventDefault(); toggleMute(); return; }
    if (ch === 'd') { e.preventDefault(); toggleDensity(); return; }
    if (ch === 's') { e.preventDefault(); toggleStreams(); return; }
  }

  function collapseActiveExpansion() {
    if (state.expandedCluster != null) {
      var anchor = document.querySelector('tr[data-cluster-id="' + esc(String(state.expandedCluster)) + '"]');
      var tbody = anchor ? anchor.closest('tbody') : null;
      if (tbody) collapseCluster(tbody);
    }
    if (state.expandedItem != null) {
      var prev = ui.itemsBody.querySelector('tr[data-item-members]');
      if (prev) prev.remove();
      state.expandedItem = null;
    }
  }

  function collapseCluster(tbody) {
    if (!tbody) return;
    const prev = tbody.querySelector('tr[data-members-for]');
    if (prev) prev.remove();
    state.expandedCluster = null;
    const btn = tbody.querySelector('.cluster-toggle');
    if (btn) btn.textContent = 'Show members';
  }

  async function toggleCluster(id, tbody) {
    if (!id || !tbody) return;
    const row = tbody.querySelector(`tr[data-cluster-id="${id}"]`);
    if (row && row.nextElementSibling && row.nextElementSibling.matches('tr[data-members-for]')) {
      collapseCluster(tbody);
      return;
    }
    collapseCluster(tbody);
    state.expandedCluster = id;
    if (!row) return;
    const btn = row.querySelector('.cluster-toggle');
    const errorEl = tbody.closest('[data-panel]')?.querySelector('.inline-error') || ui.clustersError;
    let members = state.clusterMembersCache.get(id);
    if (members == null) {
      try {
        const data = await fetchJson(`/api/v1/clusters/${id}`);
        members = Array.isArray(data.members) ? data.members : [];
        state.clusterMembersCache.set(id, members);
      } catch (err) {
        showError(errorEl, err);
        state.expandedCluster = null;
        if (btn) btn.textContent = 'Show members';
        return;
      }
    }
    const span = tbody.closest('table')?.querySelectorAll('thead th').length || 5;
    const wrap = tbody.closest('.table-wrap');
    preserveScroll(wrap, () => {
      row.insertAdjacentHTML('afterend', `<tr data-members-for="${esc(id)}"><td colspan="${span}"><div class="cluster-members">${clusterMembersHtml(members)}</div></td></tr>`);
    });
    if (btn) btn.textContent = 'Hide members';
  }

  async function toggleItemCluster(clusterId, clusterSize, btn) {
    if (!clusterId) return;
    const tr = btn.closest('tr');
    if (!tr) return;
    if (state.expandedItem === clusterId) {
      const prev = ui.itemsBody.querySelector('tr[data-item-members]');
      if (prev) prev.remove();
      state.expandedItem = null;
      btn.textContent = `Same story · ${esc(clusterSize)} sources`;
      return;
    }
    const prev = ui.itemsBody.querySelector('tr[data-item-members]');
    if (prev) {
      prev.remove();
      const prevBtn = ui.itemsBody.querySelector('.cluster-item-badge[data-expanded="true"]');
      if (prevBtn) prevBtn.textContent = `Same story · ${esc(prevBtn.getAttribute('data-cluster-size'))} sources`;
      prevBtn?.setAttribute('data-expanded', 'false');
    }
    state.expandedItem = clusterId;
    btn.setAttribute('data-expanded', 'true');
    btn.textContent = 'Collapse';
    let members = state.clusterMembersCache.get(clusterId);
    if (members == null) {
      try {
        const data = await fetchJson(`/api/v1/clusters/${clusterId}`);
        members = Array.isArray(data.members) ? data.members : [];
        state.clusterMembersCache.set(clusterId, members);
      } catch (err) {
        showError(ui.itemsError, err);
        state.expandedItem = null;
        btn.setAttribute('data-expanded', 'false');
        btn.textContent = `Same story · ${esc(clusterSize)} sources`;
        return;
      }
    }
    const wrap = ui.itemsBody.closest('.table-wrap');
    preserveScroll(wrap, () => {
      tr.insertAdjacentHTML('afterend', `<tr data-item-members="${esc(clusterId)}"><td colspan="7"><div class="cluster-members">${clusterMembersHtml(members)}</div></td></tr>`);
    });
  }

  async function loadPoison(auto = false) {
    clearError(ui.adminError);
    if (!auto) setPanelState('admin', 'loading', 'Loading…');
    state.adminBusy = true;
    try {
      const params = new URLSearchParams();
      const topic = ui.poisonTopic.value.trim();
      const size = ui.poisonLimit.value.trim() || '20';
      if (topic) params.set('topic', topic);
      params.set('size', Math.min(100, Math.max(1, Number(size) || 20)));
      params.set('page', '0');
      const data = await fetchJson('/api/v1/admin/outbox/poisoned?' + params.toString(), { admin: true });
      const items = Array.isArray(data.items) ? data.items : [];
      const wrap = ui.poisonBody.closest('.table-wrap');
      preserveScroll(wrap, () => {
        ui.poisonBody.innerHTML = items.length ? items.map(item => `
          <tr>
            <td class="mono">${esc(item.id)}</td>
            <td><div class="mono">${esc(item.topic || '')}</div><div class="detail mono">${esc(item.eventKey || '')}</div></td>
            <td><div class="mono">attempts=${esc(item.attempts)}</div><div class="detail mono">replayed=${esc(item.replayedCount)}</div></td>
            <td>${fmtTime(item.poisonedAt)}<div class="detail">${fmtTime(item.lastAttemptAt)}</div></td>
            <td class="diagnostics">${esc(item.lastError || '—')}</td>
            <td><button class="btn btn-secondary btn-replay-one" data-id="${esc(item.id)}" type="button">Replay</button></td>
          </tr>`).join('') : '<tr><td colspan="6" class="empty">No poisoned outbox entries.</td></tr>';
      });
      ui.poisonBody.querySelectorAll('.btn-replay-one').forEach(btn => {
        btn.addEventListener('click', () => replayOne(btn.getAttribute('data-id')));
      });
      ui.adminSummary.textContent = `Poison entries: ${data.totalElements} total (page ${data.page + 1}/${Math.max(1, data.totalPages)})`;
      clearError(ui.adminError);
      const now = new Date();
      state.panel.admin.lastUpdated = now;
      state.panel.admin.hasData = true;
      if (items.length === 0) {
        setPanelState('admin', 'empty', 'Empty — no poison entries');
      } else {
        setPanelState('admin', 'ready', `Last updated ${fmtClock(now)}`);
      }
    } catch (err) {
      const closed = adminClosedMessage(err);
      if (closed) {
        ui.adminSummary.textContent = closed;
      }
      if (state.panel.admin.hasData) {
        setPanelState('admin', 'stale', `Last updated ${fmtClock(state.panel.admin.lastUpdated)} — refresh failed`);
        showError(ui.adminError, err);
      } else {
        ui.poisonBody.innerHTML = '<tr><td colspan="6" class="empty">Unable to load poison entries.</td></tr>';
        setPanelState('admin', 'error', 'Error');
        showError(ui.adminError, err);
      }
    } finally {
      state.adminBusy = false;
    }
  }

  async function replayOne(id) {
    clearError(ui.adminError);
    if (!id) return;
    if (!window.confirm(`Replay poisoned outbox event ${id}?`)) return;
    state.adminBusy = true;
    try {
      await fetchJson(`/api/v1/admin/outbox/poisoned/${encodeURIComponent(id)}/replay`, { method: 'POST', admin: true });
      banner(`Replayed outbox event ${id}.`, false);
      await Promise.all([loadOutboxStats(), loadPoison()]);
    } catch (err) {
      const closed = adminClosedMessage(err);
      if (closed) ui.adminSummary.textContent = closed;
      showError(ui.adminError, err);
    } finally {
      state.adminBusy = false;
    }
  }

  async function replayBatch() {
    clearError(ui.adminError);
    const limitRaw = ui.poisonLimit.value.trim() || '50';
    const limit = Math.min(500, Math.max(1, Number(limitRaw) || 50));
    const topic = ui.poisonTopic.value.trim();
    if (!window.confirm(`Replay up to ${limit} poisoned outbox events${topic ? ` for topic ${topic}` : ''}?`)) return;
    state.adminBusy = true;
    try {
      const params = new URLSearchParams();
      params.set('limit', String(limit));
      if (topic) params.set('topic', topic);
      const data = await fetchJson('/api/v1/admin/outbox/poisoned/replay-batch?' + params.toString(), { method: 'POST', admin: true });
      banner(`Batch replay complete: replayed ${data.replayedCount}.`, false);
      await Promise.all([loadOutboxStats(), loadPoison()]);
    } catch (err) {
      const closed = adminClosedMessage(err);
      if (closed) ui.adminSummary.textContent = closed;
      showError(ui.adminError, err);
    } finally {
      state.adminBusy = false;
    }
  }

  async function cleanupPublished() {
    clearError(ui.adminError);
    if (!window.confirm('Trigger published outbox cleanup now? This deletes aged published rows according to server retention config.')) return;
    state.adminBusy = true;
    try {
      const data = await fetchJson('/api/v1/admin/outbox/cleanup', { method: 'POST', admin: true });
      banner(`Cleanup completed: deleted ${data.deleted} published rows.`, false);
      await loadOutboxStats();
    } catch (err) {
      const closed = adminClosedMessage(err);
      if (closed) ui.adminSummary.textContent = closed;
      showError(ui.adminError, err);
    } finally {
      state.adminBusy = false;
    }
  }

  function setAutoRefresh(enabled) {
    state.autoRefresh = enabled;
    ui.autoRefresh.checked = enabled;
    if (state.refreshTimer) {
      clearInterval(state.refreshTimer);
      state.refreshTimer = null;
    }
    if (enabled) {
      state.refreshTimer = setInterval(() => {
         const ae = document.activeElement;
         const adminFocused = !!ae && (ui.adminError.contains(ae) || ui.poisonBody.contains(ae) || ui.poisonTopic === ae || ui.poisonLimit === ae || ui.adminKey === ae || ui.replayBatch === ae || ui.cleanupPublished === ae || ui.poisonRefresh === ae);
         const tableFocused = !!ae && (ui.sourcesBody.contains(ae) || ui.itemsBody.contains(ae) || ui.jobsBody.contains(ae) || ui.poisonBody.contains(ae));
         if (adminFocused || tableFocused || state.adminBusy) return;
        loadHealth(true).catch(() => {});
        loadClusters(true).catch(() => {});
        loadImportance(true).catch(() => {});
        loadJobs(true).catch(() => {});
        loadSports(true).catch(() => {});
        loadWeather(true).catch(() => {});
        checkAllSavedSearches().catch(() => {});
        if (state.adminKey && !adminFocused && !state.adminBusy) loadPoison(true).catch(() => {});
      }, 15000);
    }
  }

  ui.saveKey.addEventListener('click', () => {
    state.adminKey = ui.adminKey.value.trim();
    if (state.adminKey) {
      banner('Admin key stored in memory for this tab session.', false);
      loadOutboxStats().catch(() => {});
      loadPoison().catch(() => {});
    } else {
      banner('Admin key cleared.', false);
    }
  });

  ui.clearKey.addEventListener('click', () => {
    state.adminKey = '';
    ui.adminKey.value = '';
    ui.outboxPending.textContent = '—';
    ui.outboxPublished.textContent = '—';
    ui.outboxPoison.textContent = '—';
    ui.adminSummary.textContent = 'Admin key required to view outbox stats';
    ui.poisonBody.innerHTML = '<tr><td colspan="6" class="empty">Enter admin key and load poison entries.</td></tr>';
    clearError(ui.adminError);
    setPanelState('admin', 'empty', 'Empty');
    banner('Admin key cleared from memory.', false);
  });

  ui.autoRefresh.addEventListener('change', (e) => setAutoRefresh(e.target.checked));
  ui.refreshAll.addEventListener('click', () => {
    loadHealth(false).catch(() => {});
    loadClusters(false).catch(() => {});
    loadImportance(false).catch(() => {});
    loadJobs(false).catch(() => {});
    loadSports(false).catch(() => {});
    loadWeather(false).catch(() => {});
    checkAllSavedSearches().catch(() => {});
    if (state.itemsLastQuery) loadItems(state.itemsLastQuery.cursor, null).catch(() => {});
    if (state.adminKey) loadPoison(false).catch(() => {});
  });

  document.querySelectorAll('.weather-tab[data-weather-tab]').forEach(btn => {
    btn.addEventListener('click', () => {
      const tab = btn.dataset.weatherTab;
      if (!tab || tab === state.weatherTab) return;
      state.weatherTab = tab;
      try { localStorage.setItem('feedline.weather.tab', tab); } catch (_) {}
      loadWeather(false).catch(() => {});
    });
  });

  if (ui.filterSources) {
    ui.filterSources.addEventListener('change', () => {
      state.selectedSourceIds = new Set(Array.from(ui.filterSources.selectedOptions).map(o => Number(o.value)));
      renderChips();
      updateUrlFromState();
      state.itemsCursorStack = [];
      state.itemsCursor = null;
      loadItems(null, null);
    });
  }

  ui.itemsForm.addEventListener('submit', (e) => {
    e.preventDefault();
    state.itemsCursorStack = [];
    state.itemsCursor = null;
    updateUrlFromState();
    loadItems(null, null);
  });

  ui.itemsReset.addEventListener('click', () => {
    state.selectedSourceIds.clear();
    ui.filterQ.value = '';
    state.topStories = false;
    if (ui.topStories) {
      ui.topStories.setAttribute('aria-pressed', 'false');
      ui.topStories.classList.remove('active');
    }
    setDefaultWindow();
    state.itemsCursorStack = [];
    state.itemsCursor = null;
    syncPicker();
    renderChips();
    updateUrlFromState();
    loadItems(null, null);
  });

  if (ui.topStories) {
    ui.topStories.addEventListener('click', () => {
      state.topStories = !state.topStories;
      ui.topStories.setAttribute('aria-pressed', String(state.topStories));
      ui.topStories.classList.toggle('active', state.topStories);
      state.itemsCursorStack = [];
      state.itemsCursor = null;
      updateUrlFromState();
      loadItems(null, null);
    });
  }

  ui.itemsNext.addEventListener('click', () => {
    if (!state.itemsCursor) return;
    const current = state.itemsLastQuery ? state.itemsLastQuery.cursor : null;
    loadItems(state.itemsCursor, current);
  });

  ui.itemsPrev.addEventListener('click', () => {
    if (state.itemsCursorStack.length === 0) return;
    const prev = state.itemsCursorStack.pop();
    loadItems(prev, null);
  });

  ui.poisonRefresh.addEventListener('click', () => loadPoison());
  ui.replayBatch.addEventListener('click', () => replayBatch());
  ui.cleanupPublished.addEventListener('click', () => cleanupPublished());

  ui.jobsForm.addEventListener('submit', (e) => {
    e.preventDefault();
    loadJobs(false).catch(() => {});
  });

  ui.jobsReset.addEventListener('click', () => {
    ui.jobsQ.value = '';
    state.selectedJobFilter = 'All';
    renderJobsChips();
    loadJobs(false).catch(() => {});
  });

  if (ui.jobsShowSkipped) {
    ui.jobsShowSkipped.addEventListener('change', () => {
      state.showSkippedJobs = !!ui.jobsShowSkipped.checked;
      writeLocal(JOB_SHOW_SKIPPED_KEY, state.showSkippedJobs);
      if (isJobTrackerFilter(state.selectedJobFilter)) {
        renderTrackerJobsView();
      } else {
        renderFeedJobsView();
      }
    });
  }

  if (ui.jobsBody) {
    ui.jobsBody.addEventListener('click', (e) => {
      const target = e.target;
      const btn = target && target.closest
        ? target.closest('[data-job-action]')
        : (target && target.dataset && target.dataset.jobAction ? target : null);
      if (!btn) return;
      const action = btn.dataset.jobAction;
      const key = btn.dataset.jobKey;
      if (!action || !key) return;
      const snap = state.jobRowSnapshots.get(key) || state.jobTracker[key];
      setJobState(key, action, snap);
      if (isJobTrackerFilter(state.selectedJobFilter)) {
        renderTrackerJobsView();
      } else {
        renderFeedJobsView();
      }
    });
  }

  ui.sportsForm.addEventListener('submit', (e) => {
    e.preventDefault();
    loadSports(false).catch(() => {});
  });

  ui.sportsReset.addEventListener('click', () => {
    ui.sportsQ.value = '';
    state.selectedSportsLeague = 'All';
    renderSportsChips();
    loadSports(false).catch(() => {});
  });

  if (ui.sourcesBody) {
    ui.sourcesBody.addEventListener('click', (e) => {
      const tr = e.target && typeof e.target.closest === 'function' ? e.target.closest('tr[data-source-id]') : null;
      if (!tr) return;
      const id = Number(tr.getAttribute('data-source-id'));
      if (Number.isNaN(id)) return;
      state.selectedSourceIds = new Set([id]);
      syncPicker();
      renderChips();
      updateUrlFromState();
      state.itemsCursorStack = [];
      state.itemsCursor = null;
      loadItems(null, null);
    });
  }

  ui.itemsBody.addEventListener('click', (e) => {
    const btn = e.target && typeof e.target.closest === 'function' ? e.target.closest('button.cluster-item-badge') : null;
    if (!btn) return;
    toggleItemCluster(btn.getAttribute('data-cluster-id'), btn.getAttribute('data-cluster-size'), btn);
  });

  setDefaultWindow();
  setAutoRefresh(true);
  applyDensity();
  applyMute();
  toggleStreams();
  if (ui.pauseBtn) ui.pauseBtn.textContent = state.autoRefresh ? 'Pause auto-refresh' : 'Resume auto-refresh';
  ui.pauseBtn.addEventListener('click', togglePause);
  ui.muteBtn.addEventListener('click', toggleMute);
  ui.densityBtn.addEventListener('click', toggleDensity);
  ui.streamsBtn.addEventListener('click', toggleStreams);
  document.body.addEventListener('click', onSortableHeaderClick);
  document.body.addEventListener('keydown', onKeydown);
  renderTopBarHealth();
  window.addEventListener('fl-health', renderTopBarHealth);
  initGlobalSearch();
  initSavedSearches();
  (async () => {
    await loadCategories();
    await loadHealth();
    restoreFromUrl();
    renderSourcePicker();
    renderChips();
    renderJobsChips();
    updateShowSkippedControl();
    renderSportsChips();
    updateOverallStatus();
    loadItems(null, null).catch(() => {});
    loadJobs().catch(() => {});
    loadSports().catch(() => {});
    loadWeather().catch(() => {});
    loadClusters().catch(() => {});
    loadImportance().catch(() => {});
  })();
  })();
