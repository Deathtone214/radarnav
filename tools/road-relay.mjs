// Road-data relay for RadarNav (runs on GitHub Actions every 10 minutes).
// Many state DOT work-zone feeds (USDOT WZDx format) are free and need no key, but their servers
// don't allow web pages to read them (no CORS header), so a phone browser can't load them directly.
// This script reads every keyless feed in the USDOT WZDx Feed Registry, keeps only what the app needs,
// and writes small per-feed JSON files plus an index. The workflow publishes them on the "road-data"
// branch, which the app reads from raw.githubusercontent.com (that host allows browsers).
// Feeds that need a key are fetched only if a repository secret named WZDX_KEY_<FEEDNAME> exists.
import { mkdir, readFile, writeFile } from 'node:fs/promises';

const OUT = process.argv[2] || 'out';
const PREV = 'https://raw.githubusercontent.com/Deathtone214/radarnav/road-data/road/'; // last published copy
const REGISTRY = 'https://data.transportation.gov/resource/69qe-yiui.json?$limit=500';
const KEY_HOLE = /(api_?key|apiKey|key|token|app_key)=(\[[^\]]*\]|<[^>]*>|%3c[^&]*%3e|INSERT[^&]*|YOUR[^&]*|)(?=&|$)/i;
const r5 = n => Math.round(n * 1e5) / 1e5;
const round = c => typeof c[0] === 'number' ? [r5(c[0]), r5(c[1])] : c.map(round);
const flat = g => g.type === 'Point' ? [g.coordinates] : g.type === 'LineString' || g.type === 'MultiPoint' ? g.coordinates : g.type === 'MultiLineString' || g.type === 'Polygon' ? g.coordinates.flat() : g.type === 'MultiPolygon' ? g.coordinates.flat(2) : [];
const cut = (s, n) => { s = String(s || '').replace(/\s+/g, ' ').trim(); return s.length > n ? s.slice(0, n - 1) + '…' : s; };
const slug = s => String(s || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '');

async function get1(url) {
  const ctl = new AbortController(), t = setTimeout(() => ctl.abort(), 45000);
  try {
    const r = await fetch(url, { signal: ctl.signal, headers: { 'User-Agent': 'RadarNav-road-relay (GitHub Actions)', Accept: 'application/json, application/geo+json' } });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return await r.json();
  } finally { clearTimeout(t); }
}
async function get(url, tries = 3) { // retry brief outages (503s, timeouts) with a growing pause
  for (let i = 1; ; i++) {
    try { return await get1(url); }
    catch (e) { if (i >= tries || /HTTP 4\d\d/.test(e.message)) throw e; await new Promise(r => setTimeout(r, 5000 * i)); }
  }
}
const prev = async name => { try { return await get1(PREV + name + '?t=' + Date.now()); } catch (e) { return null; } };

function convert(feed, j) { // WZDx v3/v4 and CWZ -> compact events the app draws
  const now = Date.now(), soon = now + 864e5, out = [];
  for (const f of j.features || []) {
    const p = f.properties || {}, cd = p.core_details || p, g = f.geometry;
    if (!g || !g.coordinates) continue;
    if (!flat(g).every(([x, y]) => y > 17 && y < 72 && x > -170 && x < -50)) continue; // bad or non-North-American coordinates
    const s = Date.parse(p.start_date || p.start_date_time), e = Date.parse(p.end_date || p.end_date_time);
    if ((e && e < now) || (s && s > soon) || p.event_status === 'completed') continue;
    const vi = String(p.vehicle_impact || ''), roads = (cd.road_names || (cd.road_name ? [cd.road_name] : [])).join(' / ');
    const kind = /all-lanes-closed/.test(vi) ? 'closure' : (cd.event_type === 'incident' ? 'incident' : 'work');
    out.push({
      k: kind,
      t: cut((kind === 'closure' ? 'Road closed' : kind === 'incident' ? 'Incident' : 'Work zone') + (roads ? ' · ' + roads : ''), 120),
      w: cut([cd.direction, vi && vi !== 'unknown' ? vi.replace(/-/g, ' ') : ''].filter(Boolean).join(' · '), 120),
      d: cut(cd.description, 400),
      f: s ? new Date(s).toISOString().slice(0, 10) : undefined,
      u: e ? new Date(e).toISOString().slice(0, 10) : undefined,
      g: { type: g.type, coordinates: round(g.coordinates) }
    });
  }
  return out;
}

// The registry (data.transportation.gov) sometimes answers 503 for a while: fall back to the copy saved last run.
let reg;
try { reg = await get(REGISTRY, 4); }
catch (e) {
  reg = await prev('registry.json');
  if (!reg) reg = JSON.parse(await readFile(new URL('./wzdx-registry-fallback.json', import.meta.url), 'utf8')); // snapshot from Dec 2026
  console.log('Registry unavailable (' + e.message + '): using a saved copy');
}
await mkdir(OUT + '/road', { recursive: true });
await writeFile(OUT + '/road/registry.json', JSON.stringify(reg));
const lastIdx = await prev('index.json');
const index = { updated: new Date().toISOString(), source: 'USDOT WZDx Feed Registry (data.transportation.gov 69qe-yiui)', feeds: [] };
await Promise.all(reg.filter(r => r.active !== false && r.url?.url).map(async r => {
  let url = r.url.url;
  const id = slug(r.feedname || r.issuingorganization), secret = process.env['WZDX_KEY_' + id.toUpperCase()];
  const entry = { id, state: r.state, name: r.issuingorganization || r.feedname, ok: false, n: 0 };
  const hole = KEY_HOLE.test(url), flagged = r.needapikey === true || r.needapikey === 'true';
  if (hole && !secret) { entry.note = 'needs key'; index.feeds.push(entry); return; }
  if (hole || (flagged && secret)) {
    url = KEY_HOLE.test(url) ? url.replace(KEY_HOLE, (m, k) => `${k}=${encodeURIComponent(secret)}`) : url + (url.includes('?') ? '&' : '?') + 'api_key=' + encodeURIComponent(secret);
  }
  try {
    const ev = convert(r, await get(url));
    const pts = ev.flatMap(e => flat(e.g));
    entry.ok = true; entry.n = ev.length;
    if (pts.length) entry.bbox = [Math.min(...pts.map(p => p[1])), Math.min(...pts.map(p => p[0])), Math.max(...pts.map(p => p[1])), Math.max(...pts.map(p => p[0]))].map(r5);
    await writeFile(`${OUT}/road/${id}.json`, JSON.stringify({ id, name: entry.name, updated: index.updated, ev }));
  } catch (e) {
    entry.note = flagged && !secret ? 'needs key (' + cut(e.message || String(e), 40) + ')' : cut(e.message || String(e), 80);
    const was = lastIdx?.feeds?.find(f => f.id === id && f.ok), old = was && await prev(id + '.json');
    if (old && Date.now() - Date.parse(old.updated) < 864e5) { // keep the last good copy for up to a day
      Object.assign(entry, { ok: true, n: old.ev.length, bbox: was.bbox, stale: old.stale || old.updated });
      await writeFile(`${OUT}/road/${id}.json`, JSON.stringify({ ...old, stale: old.stale || old.updated }));
    }
  }
  index.feeds.push(entry);
}));
index.feeds.sort((a, b) => String(a.state).localeCompare(String(b.state)));
await writeFile(OUT + '/road/index.json', JSON.stringify(index, null, 1));
console.log(index.feeds.map(f => `${f.ok ? 'OK ' : '-- '} ${f.state} / ${f.id}: ${f.ok ? f.n + ' events' + (f.stale ? ' (kept from ' + f.stale + ': ' + f.note + ')' : '') : f.note}`).join('\n'));
