'use strict';

/*
 * Crawler dashboard.
 *
 * SECURITY RULE for this file: text that came from a crawled web page (titles, snippets, page
 * text, URLs) is written to the screen ONLY as text nodes - never parsed as markup. Every element
 * is built with el(), which cannot parse markup. (A test in the project fails if this file ever
 * uses one of the browser's HTML-injection APIs.) The server's Content-Security-Policy is a
 * second, independent safety net behind this rule.
 */
(() => {
  const $ = (id) => document.getElementById(id);

  // ------------------------------------------------------------------ icons (inline SVG, no files)

  const ICON_PATHS = {
    check: ['M20 6 9 17l-5-5'],
    x: ['M18 6 6 18', 'M6 6l12 12'],
    clock: [{ circle: [12, 12, 10] }, 'M12 6v6l4 2'],
    ban: [{ circle: [12, 12, 10] }, 'm4.9 4.9 14.2 14.2'],
    loader: ['M21 12a9 9 0 1 1-6.219-8.56'],
    search: [{ circle: [11, 11, 8] }, 'm21 21-4.3-4.3'],
    download: ['M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4', 'm7 10 5 5 5-5', 'M12 15V3'],
    play: ['m6 3 14 9-14 9z'],
    stop: [{ rect: [6, 6, 12, 12] }],
    close: ['M18 6 6 18', 'M6 6l12 12'],
    key: ['m21 2-9.6 9.6', { circle: [7.5, 15.5, 5.5] }, 'm21 2-3 3 3 3 3-3z'],
    shield: ['M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z', 'm9 12 2 2 4-4'],
  };

  function icon(name, extraClass) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', '2');
    svg.setAttribute('stroke-linecap', 'round');
    svg.setAttribute('stroke-linejoin', 'round');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    svg.setAttribute('class', 'icon' + (extraClass ? ' ' + extraClass : ''));
    for (const part of ICON_PATHS[name] || []) {
      let node;
      if (typeof part === 'string') {
        node = document.createElementNS(svg.namespaceURI, 'path');
        node.setAttribute('d', part);
      } else if (part.circle) {
        node = document.createElementNS(svg.namespaceURI, 'circle');
        [['cx', 0], ['cy', 1], ['r', 2]].forEach(([attr, i]) => node.setAttribute(attr, part.circle[i]));
      } else {
        node = document.createElementNS(svg.namespaceURI, 'rect');
        [['x', 0], ['y', 1], ['width', 2], ['height', 3]].forEach(([attr, i]) => node.setAttribute(attr, part.rect[i]));
      }
      svg.append(node);
    }
    return svg;
  }

  function hydrateIcons(root) {
    root.querySelectorAll('[data-icon]').forEach((holder) => holder.replaceChildren(icon(holder.dataset.icon)));
  }

  // ------------------------------------------------------------------ DOM builder (never parses HTML)

  function el(tag, props, ...children) {
    const node = document.createElement(tag);
    for (const [name, value] of Object.entries(props || {})) {
      if (value === null || value === undefined || value === false) continue;
      if (name === 'class') node.className = value;
      else if (name.startsWith('on') && typeof value === 'function') node.addEventListener(name.slice(2), value);
      else node.setAttribute(name, value === true ? '' : String(value));
    }
    for (const child of children.flat()) {
      if (child === null || child === undefined || child === false) continue;
      node.append(child instanceof Node ? child : document.createTextNode(String(child)));
    }
    return node;
  }

  // ------------------------------------------------------------------ formatting

  const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
  const numberFormat = new Intl.NumberFormat();

  function when(iso) {
    return iso ? dateFormat.format(new Date(iso)) : '';
  }

  function ago(iso) {
    if (!iso) return '—';
    const seconds = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000));
    if (seconds < 10) return 'just now';
    if (seconds < 60) return seconds + ' s ago';
    if (seconds < 3600) return Math.round(seconds / 60) + ' min ago';
    if (seconds < 86400) return Math.round(seconds / 3600) + ' h ago';
    return when(iso);
  }

  function plural(n, one, many) {
    return numberFormat.format(n) + ' ' + (n === 1 ? one : many);
  }

  // ------------------------------------------------------------------ talking to the server

  class ApiError extends Error {
    constructor(status, body) {
      super((body && body.message) || 'Request failed');
      this.status = status;
      this.fieldErrors = (body && body.fieldErrors) || {};
    }
  }

  const KEY_STORE = 'crawler-api-key';

  function getKey() {
    try { return sessionStorage.getItem(KEY_STORE) || ''; } catch (e) { return ''; }
  }

  function setKey(value) {
    try {
      if (value) sessionStorage.setItem(KEY_STORE, value); else sessionStorage.removeItem(KEY_STORE);
    } catch (e) { /* storage blocked: the key just will not be remembered */ }
  }

  async function api(path, options) {
    const { method = 'GET', body } = options || {};
    const headers = { Accept: 'application/json' };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const key = getKey();
    if (method !== 'GET' && key) headers['X-API-Key'] = key;

    let response;
    try {
      response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    } catch (e) {
      throw new ApiError(0, { message: 'Cannot reach the server. Is it running?' });
    }
    const text = await response.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (e) { /* not JSON */ }
    if (!response.ok) throw new ApiError(response.status, data || { message: response.statusText });
    return data;
  }

  // ------------------------------------------------------------------ toasts

  function toast(message, kind) {
    const node = el('div', { class: 'toast' + (kind ? ' toast--' + kind : '') }, message);
    $('toasts').append(node);
    setTimeout(() => node.remove(), kind === 'error' ? 9000 : 5000);
  }

  function reportError(error, fallback) {
    if (error instanceof ApiError && error.status === 401) {
      toast('This server asks for an API key before it starts or cancels crawls.', 'warn');
      openKeyDialog();
    } else {
      toast(error instanceof ApiError ? error.message : fallback, 'error');
    }
  }

  // ------------------------------------------------------------------ state

  const PAGE_SIZE = 20;
  const ACTIVE = new Set(['PENDING', 'RUNNING']);

  const state = {
    jobs: [],
    selectedId: null,
    query: '',
    results: [],
    total: 0,
    searchToken: 0,
    shown: { pages: -1, status: '' },
  };

  const STATUS = {
    PENDING: { cls: 'pending', icon: 'clock', label: 'Waiting' },
    RUNNING: { cls: 'running', icon: 'loader', label: 'Running' },
    COMPLETED: { cls: 'completed', icon: 'check', label: 'Finished' },
    FAILED: { cls: 'failed', icon: 'x', label: 'Failed' },
    CANCELLED: { cls: 'cancelled', icon: 'ban', label: 'Cancelled' },
  };

  function statusBadge(status) {
    const info = STATUS[status] || { cls: 'neutral', icon: 'clock', label: status };
    return el('span', { class: 'badge badge--' + info.cls },
      icon(info.icon, status === 'RUNNING' ? 'icon--spin' : ''), info.label);
  }

  function chip(text) {
    return el('li', { class: 'chip' }, text);
  }

  // ------------------------------------------------------------------ health

  async function checkHealth() {
    const pill = $('health');
    let ok = false;
    try {
      const health = await api('/actuator/health');
      ok = !!health && health.status === 'UP';
    } catch (e) { ok = false; }
    pill.className = 'pill ' + (ok ? 'pill--ok' : 'pill--bad');
    pill.replaceChildren(icon(ok ? 'check' : 'x'), ok ? 'Server healthy' : 'Server not reachable');
  }

  // ------------------------------------------------------------------ the list of crawls

  function seedsCell(job) {
    const first = job.seedUrls[0] || '';
    return el('td', { class: 'cell-url hide-sm', title: job.seedUrls.join('\n') },
      first,
      job.seedUrls.length > 1 ? el('span', { class: 'cell-sub' }, '+ ' + (job.seedUrls.length - 1) + ' more') : null);
  }

  function problemsCell(job) {
    const parts = [];
    if (job.errorCount) parts.push(plural(job.errorCount, 'error', 'errors'));
    if (job.robotsSkipped) parts.push(numberFormat.format(job.robotsSkipped) + ' blocked by robots.txt');
    if (job.circuitSkipped) parts.push(numberFormat.format(job.circuitSkipped) + ' skipped (site failing)');
    return el('td', { class: 'hide-sm' }, parts.length ? parts.join(' · ') : '—');
  }

  function renderJobs() {
    $('jobs-empty').hidden = state.jobs.length > 0;
    $('jobs-table').hidden = state.jobs.length === 0;
    const rows = state.jobs.map((job) => {
      const selected = job.jobId === state.selectedId;
      const open = () => selectJob(job.jobId);
      const done = Math.min(job.pagesFetched, job.maxPages);
      return el('tr', { class: 'is-clickable', 'data-selected': selected ? 'true' : null, onclick: open },
        el('td', null,
          el('button', { class: 'link-button', type: 'button', 'aria-current': selected ? 'true' : null,
            onclick: (event) => { event.stopPropagation(); open(); } }, '#' + job.jobId),
          // On narrow screens the "Started from" column is hidden; its address moves under the number.
          el('span', { class: 'cell-sub cell-sub--seed show-sm' }, job.seedUrls[0] || '')),
        seedsCell(job),
        el('td', null, statusBadge(job.status)),
        el('td', null, el('div', { class: 'progress' },
          el('progress', { max: job.maxPages, value: done, 'aria-label': 'Pages stored for crawl ' + job.jobId }),
          el('span', { class: 'progress__text' }, numberFormat.format(job.pagesFetched) + ' / ' + numberFormat.format(job.maxPages)))),
        problemsCell(job),
        el('td', { class: 'hide-sm', title: when(job.createdAt) }, ago(job.createdAt)));
    });
    $('jobs-body').replaceChildren(...rows);
  }

  async function refreshJobs() {
    state.jobs = await api('/crawls?limit=20');
    renderJobs();
    if (state.selectedId !== null) {
      let job = state.jobs.find((candidate) => candidate.jobId === state.selectedId);
      if (!job) {
        try { job = await api('/crawls/' + state.selectedId); } catch (e) { job = null; }
      }
      if (job) showJob(job);
    }
  }

  // ------------------------------------------------------------------ one crawl in detail

  function stat(label, value, hint, tone) {
    const classes = 'stat' + (tone && value > 0 ? ' stat--' + tone : '');
    return el('li', { class: classes, title: hint },
      el('span', { class: 'stat__value' }, numberFormat.format(value)),
      el('span', { class: 'stat__label' }, label));
  }

  function showJob(job) {
    $('detail').hidden = false;
    $('detail-title').textContent = 'Crawl #' + job.jobId;
    const scope = { SAME_DOMAIN: 'same site only', SUBDOMAINS: 'site and subdomains', ANY: 'any site' }[job.domainScope] || job.domainScope;
    $('detail-sub').replaceChildren(
      statusBadge(job.status), ' ',
      job.seedUrls.join(', '), ' · up to ', plural(job.maxPages, 'page', 'pages'),
      ', ', job.maxDepth, ' clicks deep · ', scope, ' · started ', ago(job.createdAt));

    $('cancel-button').hidden = !ACTIVE.has(job.status);
    $('csv-link').setAttribute('href', '/crawls/' + job.jobId + '/export.csv');

    $('stats').replaceChildren(
      stat('Pages stored', job.pagesFetched, 'Pages fetched and saved so far'),
      stat('Waiting to be fetched', job.pagesQueued, 'Addresses found but not yet visited'),
      stat('Being worked on', job.inFlight, 'Addresses being fetched right now, or waiting their turn politely'),
      stat('Errors', job.errorCount, 'Pages that could not be fetched, or answered with an error', 'bad'),
      stat('Blocked by robots.txt', job.robotsSkipped, 'Addresses the site asked crawlers not to visit', 'warn'),
      stat('Skipped: site failing', job.circuitSkipped, 'Addresses skipped because the site kept failing (circuit breaker)', 'warn'),
      stat('Retries', job.retries, 'Extra attempts made after temporary failures'),
      stat('Found via sitemaps', job.sitemapUrls, 'Pages learned from the site\'s sitemap rather than from links'));

    // Reload the list of pages when something changed - unless the user is reading search results.
    const changed = job.pagesFetched !== state.shown.pages || job.status !== state.shown.status;
    if (changed) {
      state.shown = { pages: job.pagesFetched, status: job.status };
      if (!state.query) loadResults(true);
    }
  }

  async function selectJob(id) {
    state.selectedId = id;
    state.query = '';
    state.shown = { pages: -1, status: '' };
    $('query').value = '';
    renderJobs();
    try {
      showJob(await api('/crawls/' + id));
    } catch (e) {
      reportError(e, 'Could not load that crawl.');
      return;
    }
    await loadResults(true);
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    $('detail').scrollIntoView({ block: 'start', behavior: reduce ? 'auto' : 'smooth' });
  }

  // ------------------------------------------------------------------ search results

  function highlighted(snippet) {
    // The server marks matches with the plain characters « and »; they are turned into <mark>
    // elements here. Everything else stays text.
    const fragment = document.createDocumentFragment();
    let inMatch = false;
    for (const part of snippet.split(/([«»])/)) {
      if (part === '«') inMatch = true;
      else if (part === '»') inMatch = false;
      else if (part) fragment.append(inMatch ? el('mark', null, part) : document.createTextNode(part));
    }
    return fragment;
  }

  function resultItem(hit) {
    return el('li', { class: 'result' },
      el('button', { class: 'result__title', type: 'button', onclick: () => openPage(hit.id) }, hit.title || hit.url),
      el('p', { class: 'result__url' }, hit.url),
      hit.snippet ? el('p', { class: 'result__snippet' }, highlighted(hit.snippet)) : null,
      el('ul', { class: 'chips result__meta' }, chip('HTTP ' + hit.httpStatus), chip('depth ' + hit.depth)));
  }

  async function loadResults(reset) {
    if (state.selectedId === null) return;
    const token = ++state.searchToken;
    const offset = reset ? 0 : state.results.length;
    const params = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(offset) });
    if (state.query) params.set('query', state.query);

    let data;
    try {
      data = await api('/crawls/' + state.selectedId + '/pages?' + params);
    } catch (e) {
      if (token === state.searchToken) reportError(e, 'The search failed.');
      return;
    }
    if (token !== state.searchToken) return;       // an older request finished late: ignore it

    state.results = reset ? data.results : state.results.concat(data.results);
    state.total = data.total;
    $('results').replaceChildren(...state.results.map(resultItem));
    $('more-button').hidden = state.results.length >= state.total;

    let meta;
    if (state.query) {
      meta = state.total === 0
        ? 'No page matches “' + state.query + '”.'
        : plural(state.total, 'page matches', 'pages match') + ' “' + state.query + '”, best match first.';
    } else {
      meta = state.total === 0 ? 'No pages stored yet.' : 'Showing ' + state.results.length + ' of ' + plural(state.total, 'page', 'pages') + '.';
    }
    $('results-meta').textContent = meta;
  }

  // ------------------------------------------------------------------ one page, in full

  async function openPage(id) {
    let page;
    try {
      page = await api('/pages/' + id);
    } catch (e) {
      reportError(e, 'Could not load that page.');
      return;
    }
    $('page-title').textContent = page.title || page.url;

    const link = el('a', { href: page.url, target: '_blank', rel: 'noopener noreferrer' }, page.url);
    $('page-url').replaceChildren(/^https?:\/\//i.test(page.url) ? link : page.url);

    $('page-meta').replaceChildren(
      chip('HTTP ' + page.httpStatus), chip('depth ' + page.depth),
      page.contentType ? chip(page.contentType) : null,
      chip('fetched ' + when(page.fetchedAt)),
      chip(plural(page.linkCount, 'link', 'links') + ' found'));

    const paragraphs = (page.cleanText || '').split(/\n{2,}/).filter((text) => text.trim());
    $('page-text').replaceChildren(...(paragraphs.length
      ? paragraphs.map((text) => el('p', null, text))
      : [el('p', { class: 'reader__empty' }, 'No text was kept for this page - it was not an HTML page, or it could not be fetched.')]));
    $('page-text').scrollTop = 0;

    const box = $('page-links');
    box.hidden = page.links.length === 0;
    box.open = false;
    $('page-links-summary').textContent = 'Links found on this page (' + numberFormat.format(page.linkCount) + ')';
    $('page-links-list').replaceChildren(...page.links.map((target) => el('li', null, target)));

    $('page-dialog').showModal();
  }

  // ------------------------------------------------------------------ the sites the crawler has met

  const ROBOTS = {
    OK: ['completed', 'Found, obeyed'],
    NOT_FOUND: ['neutral', 'None (all allowed)'],
    UNREACHABLE: ['failed', 'Unreachable (blocked)'],
  };
  const BREAKER = {
    CLOSED: ['completed', 'Normal'],
    OPEN: ['failed', 'Stopped (failing)'],
    HALF_OPEN: ['pending', 'Testing'],
  };

  function stateBadge(table, key) {
    const [cls, label] = table[key] || ['neutral', key || '—'];
    return el('span', { class: 'badge badge--' + cls }, label);
  }

  async function refreshDomains() {
    const domains = await api('/domains?limit=30');
    $('domains-empty').hidden = domains.length > 0;
    $('domains-table').hidden = domains.length === 0;
    $('domains-body').replaceChildren(...domains.map((domain) => el('tr', null,
      el('td', { class: 'cell-url' }, domain.domain),
      el('td', null, stateBadge(ROBOTS, domain.robotsStatus)),
      el('td', null, domain.crawlDelaySeconds ? domain.crawlDelaySeconds + ' s (site\'s request)' : 'default'),
      el('td', { class: 'hide-sm num' }, String(domain.sitemapCount)),
      el('td', null, stateBadge(BREAKER, domain.breakerState)),
      el('td', { class: 'hide-sm', title: when(domain.lastFetchedAt) }, ago(domain.lastFetchedAt)))));
  }

  // ------------------------------------------------------------------ starting and cancelling

  function parseSeeds(text) {
    return text.split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
      .map((line) => (/^[a-z][a-z0-9+.-]*:/i.test(line) ? line : 'https://' + line));    // "example.com" -> https://example.com
  }

  function showSeedsError(message) {
    const box = $('seeds-error');
    box.hidden = !message;
    box.textContent = message || '';
    $('seeds').setAttribute('aria-invalid', message ? 'true' : 'false');
  }

  async function startCrawl(event) {
    event.preventDefault();
    const seeds = parseSeeds($('seeds').value);
    const depth = Number.parseInt($('depth').value, 10);
    const pages = Number.parseInt($('pages').value, 10);

    if (seeds.length === 0) { showSeedsError('Enter at least one web address.'); $('seeds').focus(); return; }
    if (seeds.length > 50) { showSeedsError('At most 50 addresses at a time.'); return; }
    if (!(depth >= 0 && depth <= 10)) { toast('"How far to go" must be a number from 0 to 10.', 'error'); $('depth').focus(); return; }
    if (!(pages >= 1 && pages <= 5000)) { toast('"Page limit" must be a number from 1 to 5000.', 'error'); $('pages').focus(); return; }
    showSeedsError('');

    const button = $('start-button');
    button.disabled = true;
    $('start-label').textContent = 'Starting…';
    try {
      const created = await api('/crawls', { method: 'POST', body: { seedUrls: seeds, maxDepth: depth, maxPages: pages, domainScope: $('scope').value } });
      toast('Crawl #' + created.jobId + ' started.');
      await refreshJobs();
      await selectJob(created.jobId);
    } catch (e) {
      if (e instanceof ApiError && e.status === 400 && e.fieldErrors.seedUrls) showSeedsError(e.fieldErrors.seedUrls);
      else if (e instanceof ApiError && e.status === 400 && /http/i.test(e.message)) showSeedsError(e.message);
      else reportError(e, 'Could not start the crawl.');
    } finally {
      button.disabled = false;
      $('start-label').textContent = 'Start crawl';
      schedule();
    }
  }

  async function cancelCrawl() {
    if (state.selectedId === null) return;
    try {
      await api('/crawls/' + state.selectedId + '/cancel', { method: 'POST' });
      toast('Cancelling crawl #' + state.selectedId + '…');
      await refreshJobs();
    } catch (e) {
      reportError(e, 'Could not cancel the crawl.');
    }
  }

  // ------------------------------------------------------------------ API key dialog

  function openKeyDialog() {
    $('key-input').value = getKey();
    if (!$('key-dialog').open) $('key-dialog').showModal();
    $('key-input').focus();
  }

  // ------------------------------------------------------------------ polling

  let pollTimer = null;

  function schedule() {
    clearTimeout(pollTimer);
    const busy = state.jobs.some((job) => ACTIVE.has(job.status));
    pollTimer = setTimeout(async () => {
      if (!document.hidden) {
        try { await refreshJobs(); } catch (e) { /* the health pill already says the server is away */ }
      }
      schedule();
    }, busy ? 1500 : 5000);
  }

  async function refreshAll() {
    await Promise.allSettled([checkHealth(), refreshJobs(), refreshDomains()]);
  }

  // ------------------------------------------------------------------ start-up

  function init() {
    hydrateIcons(document);

    $('start-form').addEventListener('submit', startCrawl);
    $('seeds').addEventListener('input', () => showSeedsError(''));
    $('example-button').addEventListener('click', () => {
      $('seeds').value = 'https://books.toscrape.com/';
      $('depth').value = '1';
      $('pages').value = '20';
      showSeedsError('');
    });

    $('cancel-button').addEventListener('click', cancelCrawl);
    $('search-form').addEventListener('submit', (event) => {
      event.preventDefault();
      state.query = $('query').value.trim();
      loadResults(true);
    });
    $('more-button').addEventListener('click', () => loadResults(false));

    $('page-close').addEventListener('click', () => $('page-dialog').close());
    $('page-dialog').addEventListener('click', (event) => { if (event.target === $('page-dialog')) $('page-dialog').close(); });

    $('key-button').addEventListener('click', openKeyDialog);
    $('key-form').addEventListener('submit', () => { setKey($('key-input').value.trim()); toast($('key-input').value.trim() ? 'API key saved for this tab.' : 'API key removed.'); });
    $('key-clear').addEventListener('click', () => { setKey(''); $('key-input').value = ''; toast('API key removed.'); $('key-dialog').close(); });
    $('key-cancel').addEventListener('click', () => $('key-dialog').close());

    document.addEventListener('visibilitychange', () => { if (!document.hidden) refreshAll(); });
    setInterval(() => { if (!document.hidden) checkHealth(); }, 10000);
    setInterval(() => { if (!document.hidden) refreshDomains().catch(() => {}); }, 5000);

    refreshAll().then(schedule);
  }

  init();
})();
