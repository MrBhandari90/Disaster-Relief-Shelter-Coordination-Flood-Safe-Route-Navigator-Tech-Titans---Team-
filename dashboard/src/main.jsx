import { useCallback, useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'

let token = null // memory only: reloading the page signs out
async function api(path, method = 'GET', body) {
  const r = await fetch('/api/v1' + path, { method, body: body && JSON.stringify(body),
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) } })
  const data = await r.json().catch(() => ({}))
  if (!r.ok) throw new Error(Array.isArray(data.detail) ? data.detail.map(d => d.loc.at(-1) + ': ' + d.msg).join('; ') : data.detail || 'Server error ' + r.status)
  return data
}
const when = t => t ? new Date(/Z|\+/.test(t) ? t : t + 'Z').toLocaleString() : '—'
const HAZARDS = '/hazards?min_lat=-90&max_lat=90&min_lon=-180&max_lon=180&limit=500&status='

function Login({ done }) {
  const [error, setError] = useState('')
  return <form onSubmit={async e => {
    e.preventDefault()
    try {
      const r = await api('/auth/login', 'POST', Object.fromEntries(new FormData(e.target)))
      if (r.user.role !== 'ADMIN') throw new Error('Administrator account required')
      token = r.access_token; done()
    } catch (x) { setError(x.message) }
  }}><h1>ResQ Admin</h1><input name="email" type="email" placeholder="Email" required /><input name="password" type="password" placeholder="Password" required /><button>Sign in</button><p className="err">{error}</p></form>
}

const FIELDS = ['name', 'address', 'latitude', 'longitude', 'beds_total', 'beds_occupied', 'food_available', 'food_total', 'medical_available', 'medical_total']
function ShelterForm({ shelter, close, run }) {
  const res = shelter.resources || {}
  const [f, set] = useState({ ...shelter, is_open: !!shelter.is_open,
    beds_total: res.beds?.total ?? '', beds_occupied: res.beds ? res.beds.total - res.beds.available : '',
    food_available: res.food?.available ?? '', food_total: res.food?.total ?? '',
    medical_available: res.medical?.available ?? '', medical_total: res.medical?.total ?? '' })
  async function save(e) {
    e.preventDefault()
    const details = { name: f.name, address: f.address, latitude: Number(f.latitude), longitude: Number(f.longitude) }
    const stock = {}
    for (const [k, a, b] of [['beds', 'beds_occupied', 'beds_total'], ['food', 'food_available', 'food_total'], ['medical', 'medical_available', 'medical_total']])
      if (f[a] !== '' && f[b] !== '') stock[k] = { total: Number(f[b]), available: k === 'beds' ? f[b] - f[a] : Number(f[a]) }
    const ok = await run(async () => {
      const id = shelter.id || (await api('/shelters', 'POST', details)).id
      // Stock first: a version conflict stops the save before anything else changes.
      if (Object.keys(stock).length) await api(`/shelters/${id}/resources`, 'PATCH', { expected_version: shelter.resource_version || 0, ...stock })
      if (shelter.id) await api('/shelters/' + id, 'PATCH', details)
      await api(`/shelters/${id}/status`, 'PATCH', { is_open: f.is_open })
    })
    if (ok) close()
  }
  return <article><form onSubmit={save}>
    {FIELDS.map((k, i) => <label key={k}>{k.replace('_', ' ')} <input required={i < 4} type={i < 2 ? 'text' : 'number'} step={i < 4 ? 'any' : 1} min={i > 3 ? 0 : undefined} value={f[k] ?? ''} onChange={e => set({ ...f, [k]: e.target.value })} /></label>)}
    <label><input type="checkbox" checked={f.is_open} onChange={e => set({ ...f, is_open: e.target.checked })} /> open</label>
    <button>Save</button><button type="button" onClick={close}>Cancel</button>
  </form></article>
}

function SosMap({ alerts, focusId }) {
  const hostRef = useRef(null)
  const mapRef = useRef(null)
  const layerRef = useRef(null)

  useEffect(() => {
    if (!hostRef.current || mapRef.current) return
    const map = L.map(hostRef.current).setView([15.36, 75.13], 12)
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map)
    const layer = L.layerGroup().addTo(map)
    mapRef.current = map
    layerRef.current = layer
    return () => { map.remove(); mapRef.current = null; layerRef.current = null }
  }, [])

  useEffect(() => {
    const map = mapRef.current, layer = layerRef.current
    if (!map || !layer) return
    layer.clearLayers()
    const mapped = alerts.filter(a => a.latitude != null && a.longitude != null)
    const markers = new Map()
    mapped.forEach(a => {
      const m = L.circleMarker([a.latitude, a.longitude], {
        radius: 10, color: '#111', weight: 2, fillColor: a.status === 'ACKNOWLEDGED' ? '#f57c00' : '#c62828', fillOpacity: 0.9,
      })
      const esc = s => String(s || '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
      m.bindPopup(
        `<b>${esc(a.sender_name || a.sender_id)}</b> (${esc(a.category)} · ${a.headcount})<br/>` +
        `${esc(a.notes || 'No description')}<br/>` +
        `Status: ${esc(a.status)}${a.location_is_last_known ? ' · LAST KNOWN' : ''}${a.location_stale ? ' · STALE' : ''}<br/>` +
        `<small>Captured: ${esc(when(a.location_captured_at))}</small>`
      )
      m.addTo(layer)
      markers.set(a.id, m)
    })
    if (focusId && markers.has(focusId)) {
      const target = markers.get(focusId)
      map.setView(target.getLatLng(), 15)
      target.openPopup()
    } else if (mapped.length === 1) {
      map.setView([mapped[0].latitude, mapped[0].longitude], 14)
    } else if (mapped.length > 1) {
      map.fitBounds(mapped.map(a => [a.latitude, a.longitude]), { padding: [32, 32] })
    }
  }, [alerts, focusId])

  return <div ref={hostRef} style={{ height: 320, borderRadius: 8, border: '1px solid #8886', marginBottom: '0.75rem' }} />
}

function App() {
  const [signedIn, setSignedIn] = useState(false)
  const [data, setData] = useState(null)
  const [error, setError] = useState('')
  const [edit, setEdit] = useState(null)
  const [focusSosId, setFocusSosId] = useState(null)
  const load = useCallback(async () => {
    try {
      const shelters = []
      let page = 1, part
      do { part = await api(`/shelters?page_size=100&page=${page++}`); shelters.push(...part.items) } while (part.items.length && shelters.length < part.total)
      const [pending, verified, sos, community] = await Promise.all([
        api(HAZARDS + 'PENDING'),
        api(HAZARDS + 'VERIFIED'),
        api('/sos?limit=200'),
        api('/community/admin/overview').catch(() => ({ active_events: [], resolved_events: [], push_configured: false })),
      ])
      setData({ shelters, pending, verified, sos, community, at: new Date() }); setError('')
    } catch (x) { setError('Could not refresh: ' + x.message) }
  }, [])
  useEffect(() => {
    if (!signedIn) return
    load(); const t = setInterval(load, 15000); return () => clearInterval(t)
  }, [signedIn, load])
  const [failed, setFailed] = useState('')
  const run = async action => {
    setFailed('')
    try { await action(); return true } catch (x) { setFailed(x.message); return false } finally { load() }
  }
  if (!signedIn) return <Login done={() => setSignedIn(true)} />
  if (!data) return <p className={error && 'err'}>{error || 'Loading…'}</p>
  const open = data.shelters.filter(s => s.is_open)
  const hazard = h => <article key={h.id}><b>{h.category} · {h.severity} · {h.status}</b><div>{h.description}</div>
    <small>{h.latitude.toFixed(5)}, {h.longitude.toFixed(5)} · {when(h.created_at)}</small><br />
    {h.status === 'PENDING' ? <>
      <button onClick={() => run(() => api(`/hazards/${h.id}/verify`, 'POST'))}>Verify</button>
      <button onClick={() => { const reason = prompt('Reason for rejection'); if (reason) run(() => api(`/hazards/${h.id}/reject`, 'POST', { reason })) }}>Reject</button>
    </> : <button onClick={() => run(() => api(`/hazards/${h.id}/expire`, 'POST'))}>Expire (road cleared)</button>}</article>
  return <main>
    <h1>ResQ Admin</h1>
    <p>Updated {data.at.toLocaleTimeString()} <button onClick={load}>Refresh</button></p>
    <p className="err" role="alert">{[error, failed].filter(Boolean).join(' · ')}</p>
    <h2>Overview</h2>
    <p>{open.length}/{data.shelters.length} shelters open · {open.reduce((n, s) => n + (s.resources.beds?.available || 0), 0)} beds free · {data.pending.total} pending hazards · {data.sos.total} active SOS</p>
    <h2>Shelters <button onClick={() => setEdit({})}>Add</button></h2>
    {edit && <ShelterForm key={edit.id || 'new'} shelter={edit} close={() => setEdit(null)} run={run} />}
    {data.shelters.map(s => <article key={s.id}><b>{s.name}</b> — {s.is_open ? 'Open' : 'Closed'}{s.is_demo && ' · DEMO DATA'}
      <div>{['beds', 'food', 'medical'].map(k => { const r = s.resources[k]; return r ? `${k}: ${k === 'beds' ? `${r.total - r.available}/${r.total} occupied` : `${r.available}/${r.total} available`}` : `${k}: unknown` }).join(' · ')}</div>
      <small>{s.latitude}, {s.longitude}</small> <button onClick={() => setEdit(s)}>Edit</button></article>)}
    <h2>Hazards</h2>
    <p>Pending reports never affect routing. A verified report applies only if it matches one road segment within 30 m.</p>
    {[...data.pending.items, ...data.verified.items].map(hazard)}
    <h2>SOS inbox</h2>
    <p><b>SIMULATED DISPATCH:</b> no emergency service is contacted.</p>
    <SosMap alerts={data.sos.items} focusId={focusSosId} />
    {data.sos.items.map(a => <article key={a.id}><b>{a.sender_name || a.sender_id} · {a.category} · {a.headcount} people</b>
      <div>Emergency description: {a.notes || 'not given'}</div>
      <div>Location: {a.latitude == null ? 'not sent' : `${a.latitude.toFixed(6)}, ${a.longitude.toFixed(6)} (±${a.accuracy_m ?? '?'} m, captured ${when(a.location_captured_at)}${a.location_is_last_known ? ', LAST KNOWN' : ''}${a.location_stale ? ', STALE' : ''})`}</div>
      <div>Server received: {when(a.created_at)}</div>
      <div>Responder: {a.status === 'ACKNOWLEDGED' ? 'acknowledged ' + when(a.updated_at) : 'NOT acknowledged'}</div>
      {a.latitude != null && <button onClick={() => setFocusSosId(a.id)}>Show on map</button>}
      <button onClick={() => run(() => api(`/sos/${a.id}/${a.status === 'ACKNOWLEDGED' ? 'resolve' : 'acknowledge'}`, 'POST'))}>{a.status === 'ACKNOWLEDGED' ? 'Resolve' : 'Acknowledge'}</button></article>)}
    <h2>Community Emergency Response</h2>
    <p>
      Push service: <b>{data.community.push_configured ? 'Firebase Admin configured' : 'Credentials not configured on server'}</b>
      {' · '}
      <button onClick={() => run(() => api('/community/admin/dispatch-retries', 'POST'))}>Retry pending pushes</button>
    </p>
    <h3>Active Community Events ({data.community.active_events.length})</h3>
    {data.community.active_events.length === 0 ? <p>No active community emergency events.</p> : data.community.active_events.map(ev => (
      <article key={ev.event_id}>
        <b>{ev.sender_name || ev.sos_id} · {ev.category} · {ev.lifecycle_status}</b> (SOS status: {ev.sos_status})
        <div>Location: {ev.latitude == null ? 'not provided' : `${ev.latitude.toFixed(6)}, ${ev.longitude.toFixed(6)}`}</div>
        <div>Eligible nearby users: {ev.eligible_count} · Attempts: {ev.notification_attempts} · Sent: {ev.sent_count} · Confirmed: {ev.confirmed_delivery_count} · Responders accepted: {ev.accepted_responders_count}</div>
        <div>Created: {when(ev.created_at)} · Updated: {when(ev.updated_at)} · Expires: {when(ev.expires_at)}</div>
        {ev.latitude != null && <button onClick={() => setFocusSosId(ev.sos_id)}>Show on map</button>}
        <button onClick={() => run(() => api(`/community/sos/${ev.sos_id}/resolve`, 'POST'))}>Resolve Emergency</button>
      </article>
    ))}
    <h3>Resolved Community Emergencies ({data.community.resolved_events.length})</h3>
    {data.community.resolved_events.slice(0, 20).map(ev => (
      <article key={ev.event_id}>
        <b>{ev.sender_name || ev.sos_id} · {ev.category} · {ev.lifecycle_status}</b>
        <div>Eligible: {ev.eligible_count} · Sent: {ev.sent_count} · Confirmed: {ev.confirmed_delivery_count} · Responders: {ev.accepted_responders_count}</div>
        <div>Created: {when(ev.created_at)} · Updated: {when(ev.updated_at)}</div>
      </article>
    ))}
  </main>
}
createRoot(document.getElementById('root')).render(<App />)
