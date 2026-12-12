import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import 'leaflet/dist/leaflet.css'
import './styles.css'
import { ApiError, api, clearAuthToken, formatTime, setAuthToken } from './api'
import {
  BrandCross,
  HazardIcon,
  LogoutIcon,
  MapPinIcon,
  MenuIcon,
  OverviewIcon,
  RefreshIcon,
  RoadIcon,
  SafeZoneIcon,
  SettingsIcon,
  ShelterIcon,
  SosIcon,
} from './components/Icons'
import CrisisMap from './components/CrisisMap'
import {
  ConfirmDialog,
  RejectHazardModal,
  RoadBlockFormModal,
  SafeZoneFormModal,
  ShelterFormModal,
} from './components/Modals'

const NAV_ITEMS = [
  { id: 'overview', label: 'Overview', Icon: OverviewIcon },
  { id: 'hazards', label: 'Hazard Reports', Icon: HazardIcon },
  { id: 'shelters', label: 'Relief Shelters', Icon: ShelterIcon },
  { id: 'safeZones', label: 'Safe Zones', Icon: SafeZoneIcon },
  { id: 'roads', label: 'Blocked Roads', Icon: RoadIcon },
  { id: 'sos', label: 'Emergency SOS', Icon: SosIcon },
  { id: 'settings', label: 'Settings', Icon: SettingsIcon },
]

function hazardBadge(status) {
  switch (status) {
    case 'PENDING': return <span className="badge badge-orange"><span className="badge-dot" />Pending</span>
    case 'VERIFIED': return <span className="badge badge-red"><span className="badge-dot" />Confirmed</span>
    case 'REJECTED': return <span className="badge badge-gray"><span className="badge-dot" />Rejected</span>
    case 'EXPIRED': return <span className="badge badge-green"><span className="badge-dot" />Resolved</span>
    default: return <span className="badge badge-gray">{status}</span>
  }
}

function severityBadge(severity) {
  switch (severity) {
    case 'CRITICAL':
    case 'HIGH':
      return <span className="badge badge-red">{severity}</span>
    case 'MODERATE':
      return <span className="badge badge-orange">{severity}</span>
    default:
      return <span className="badge badge-gray">{severity}</span>
  }
}

function sosBadge(status) {
  if (status === 'ACKNOWLEDGED') return <span className="badge badge-orange">Acknowledged</span>
  if (status === 'RESOLVED') return <span className="badge badge-green">Resolved</span>
  return <span className="badge badge-red">Active</span>
}

function LoginScreen({ onAuthenticated }) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const handleSubmit = async e => {
    e.preventDefault()
    setError('')
    setBusy(true)
    try {
      const res = await api('/auth/login', 'POST', { email: email.trim(), password })
      if (res.user?.role !== 'ADMIN') {
        throw new Error('Administrator account required to access operations console.')
      }
      setAuthToken(res.access_token)
      onAuthenticated(res.user)
    } catch (err) {
      setError(err.message || 'Sign in failed.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="auth-shell">
      <div className="auth-card">
        <div className="auth-brand">
          <div className="brand-mark"><BrandCross /></div>
          <div>
            <h1>ResQ Operations</h1>
            <p>Administrator sign-in</p>
          </div>
        </div>
        {error && (
          <div className="banner banner-danger" role="alert" style={{ marginBottom: 16 }}>
            <span>{error}</span>
          </div>
        )}
        <form onSubmit={handleSubmit}>
          <div className="form-group">
            <label className="form-label" htmlFor="login-email">Email Address</label>
            <input
              id="login-email"
              className="input"
              type="email"
              required
              autoComplete="email"
              value={email}
              onChange={e => setEmail(e.target.value)}
              placeholder="admin@resq.org"
            />
          </div>
          <div className="form-group">
            <label className="form-label" htmlFor="login-pass">Password</label>
            <input
              id="login-pass"
              className="input"
              type="password"
              required
              autoComplete="current-password"
              value={password}
              onChange={e => setPassword(e.target.value)}
              placeholder="Enter administrator password"
            />
          </div>
          <button type="submit" className="btn btn-primary" style={{ width: '100%', padding: '10px 14px' }} disabled={busy}>
            {busy ? 'Signing in…' : 'Sign in to Dashboard'}
          </button>
        </form>
      </div>
    </div>
  )
}

function App() {
  const [adminUser, setAdminUser] = useState(null)
  const [section, setSection] = useState('overview')
  const [sidebarOpen, setSidebarOpen] = useState(false)
  const [pollMs, setPollMs] = useState(15000)

  const [data, setData] = useState(null)
  const [syncing, setSyncing] = useState(false)
  const [serverConnected, setServerConnected] = useState(true)
  const [syncError, setSyncError] = useState('')
  const [actionError, setActionError] = useState('')
  const [actionBusy, setActionBusy] = useState(false)
  const inFlightRef = useRef(false)

  // Filters & focus states
  const [hazardFilter, setHazardFilter] = useState('ALL')
  const [hazardQuery, setHazardQuery] = useState('')
  const [mapFocus, setMapFocus] = useState(null)

  // Modals
  const [shelterModal, setShelterModal] = useState(null)
  const [safeZoneModal, setSafeZoneModal] = useState(false)
  const [roadModal, setRoadModal] = useState(false)
  const [rejectModal, setRejectModal] = useState(null)
  const [confirmModal, setConfirmModal] = useState(null)

  const load = useCallback(async () => {
    if (inFlightRef.current) return
    inFlightRef.current = true
    setSyncing(true)
    try {
      const shelters = []
      let page = 1
      let part
      do {
        part = await api(`/shelters?page_size=100&page=${page++}`)
        shelters.push(...part.items)
      } while (part.items.length > 0 && shelters.length < part.total)

      const [hazardsPage, sos, community, safeZones, blockedRoads, routeStatus] = await Promise.all([
        api('/hazards?min_lat=-90&max_lat=90&min_lon=-180&max_lon=180&limit=500'),
        api('/sos?limit=200'),
        api('/community/admin/overview').catch(() => null),
        api('/safe-zones?include_inactive=true').catch(() => null),
        api('/roads/blocked').catch(() => null),
        api('/routes/status').catch(() => null),
      ])

      setData({
        shelters,
        hazards: hazardsPage.items || [],
        sos: sos.items || [],
        sosTotal: sos.total ?? (sos.items?.length || 0),
        community,
        safeZones,
        blockedRoads,
        routeStatus,
        syncedAt: new Date(),
      })
      setServerConnected(true)
      setSyncError('')
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        clearAuthToken()
        setAdminUser(null)
        return
      }
      if (err?.isNetwork) {
        setServerConnected(false)
        setSyncError('Cannot connect to server. Showing last loaded records.')
      } else {
        setSyncError(err.message || 'Unable to refresh dashboard data.')
      }
    } finally {
      inFlightRef.current = false
      setSyncing(false)
    }
  }, [])

  useEffect(() => {
    if (!adminUser) return
    load()
    if (!pollMs) return undefined
    const timer = setInterval(load, pollMs)
    return () => clearInterval(timer)
  }, [adminUser, pollMs, load])

  const runAction = async fn => {
    setActionError('')
    setActionBusy(true)
    try {
      await fn()
      await load()
      return true
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        clearAuthToken()
        setAdminUser(null)
        return false
      }
      // Single failed operation shows an action alert without marking whole server disconnected.
      setActionError(err.message || 'Operation could not be completed.')
      return false
    } finally {
      setActionBusy(false)
    }
  }

  const focusOnMap = (targetSection, lat, lon) => {
    setMapFocus({ lat, lon, zoom: 16, ts: Date.now() })
    setSection(targetSection)
    setSidebarOpen(false)
  }

  const metrics = useMemo(() => {
    if (!data) return null
    const openShelters = data.shelters.filter(s => s.is_open)
    const pendingHazards = data.hazards.filter(h => h.status === 'PENDING')
    const confirmedHazards = data.hazards.filter(h => h.status === 'VERIFIED')
    const activeSos = data.sos.filter(a => a.status !== 'RESOLVED')
    const freeBeds = openShelters.reduce((sum, s) => sum + (s.resources?.beds?.available || 0), 0)
    return {
      totalShelters: data.shelters.length,
      openShelters: openShelters.length,
      freeBeds,
      pendingHazards: pendingHazards.length,
      confirmedHazards: confirmedHazards.length,
      activeSos: activeSos.length,
      blockedRoadsCount: data.blockedRoads?.graph_available ? data.blockedRoads.total : null,
    }
  }, [data])

  const filteredHazards = useMemo(() => {
    if (!data) return []
    const q = hazardQuery.trim().toLowerCase()
    return data.hazards.filter(h => {
      if (hazardFilter !== 'ALL' && h.status !== hazardFilter) return false
      if (!q) return true
      return (
        h.category.toLowerCase().includes(q) ||
        h.description.toLowerCase().includes(q) ||
        h.severity.toLowerCase().includes(q) ||
        `${h.latitude},${h.longitude}`.includes(q)
      )
    })
  }, [data, hazardFilter, hazardQuery])

  if (!adminUser) return <LoginScreen onAuthenticated={setAdminUser} />

  const currentNav = NAV_ITEMS.find(n => n.id === section) || NAV_ITEMS[0]

  return (
    <div className="app-layout">
      <div className={`sidebar-overlay ${sidebarOpen ? 'open' : ''}`} onClick={() => setSidebarOpen(false)} />
      <aside className={`sidebar ${sidebarOpen ? 'open' : ''}`} aria-label="Primary Navigation">
        <div className="sidebar-header">
          <div className="sidebar-brand">
            <div className="brand-mark"><BrandCross /></div>
            <div>
              <div className="sidebar-title">ResQ Admin</div>
              <div className="sidebar-sub">Disaster Operations</div>
            </div>
          </div>
          <button type="button" className="btn btn-ghost btn-sm mobile-only" onClick={() => setSidebarOpen(false)}>✕</button>
        </div>

        <nav className="sidebar-nav">
          {NAV_ITEMS.map(({ id, label, Icon }) => {
            let count = null
            let urgent = false
            if (metrics) {
              if (id === 'hazards' && metrics.pendingHazards > 0) { count = metrics.pendingHazards; urgent = true }
              if (id === 'shelters') count = `${metrics.openShelters}/${metrics.totalShelters}`
              if (id === 'sos' && metrics.activeSos > 0) { count = metrics.activeSos; urgent = true }
              if (id === 'roads' && metrics.blockedRoadsCount != null) count = metrics.blockedRoadsCount
              if (id === 'safeZones' && data?.safeZones) count = data.safeZones.items.filter(z => z.is_active).length
            }
            return (
              <button
                key={id}
                type="button"
                className={`nav-item ${section === id ? 'active' : ''}`}
                onClick={() => {
                  setSection(id)
                  setSidebarOpen(false)
                }}
              >
                <span className="nav-left"><Icon /><span>{label}</span></span>
                {count !== null && <span className={`nav-badge ${urgent ? 'urgent' : ''}`}>{count}</span>}
              </button>
            )
          })}
        </nav>

        <div className="sidebar-footer">
          <div style={{ fontWeight: 600, color: 'var(--text)' }}>{adminUser.full_name}</div>
          <div>{adminUser.email}</div>
        </div>
      </aside>

      <div className="main-area">
        <header className="topbar">
          <div className="topbar-left">
            <button type="button" className="btn btn-sm mobile-only" onClick={() => setSidebarOpen(true)} aria-label="Open menu">
              <MenuIcon />
            </button>
            <h1 className="topbar-title">{currentNav.label}</h1>
          </div>

          <div className="topbar-right">
            <span className={`badge ${serverConnected ? 'badge-green' : 'badge-orange'}`}>
              <span className="badge-dot" />
              {serverConnected ? 'Server Connected' : 'Connection Interrupted'}
            </span>
            {data?.syncedAt && (
              <span className="sync-meta">Synced {data.syncedAt.toLocaleTimeString()}</span>
            )}
            <button type="button" className="btn btn-sm" onClick={load} disabled={syncing}>
              <RefreshIcon />
              <span>{syncing ? 'Refreshing…' : 'Refresh'}</span>
            </button>
            <button
              type="button"
              className="btn btn-sm"
              onClick={() => {
                clearAuthToken()
                setAdminUser(null)
                setData(null)
              }}
            >
              <LogoutIcon />
              <span>Sign out</span>
            </button>
          </div>
        </header>

        <main className="content">
          {syncError && (
            <div className="banner banner-warning" role="alert">
              <span>{syncError}</span>
              <button type="button" className="btn btn-sm" onClick={() => setSyncError('')}>Dismiss</button>
            </div>
          )}
          {actionError && (
            <div className="banner banner-danger" role="alert">
              <span>{actionError}</span>
              <button type="button" className="btn btn-sm" onClick={() => setActionError('')}>Dismiss</button>
            </div>
          )}

          {!data ? (
            <div className="card">
              <div className="empty-state">
                <strong>Loading operations data…</strong>
                Fetching live shelter, hazard, safe zone, and SOS records.
              </div>
            </div>
          ) : (
            <>
              {section === 'overview' && (
                <>
                  <section className="stats-grid" aria-label="Operational Summary">
                    <div className="stat-card">
                      <div className="stat-label">Total Relief Shelters</div>
                      <div className="stat-value">{metrics.totalShelters}</div>
                      <div className="stat-hint">{metrics.freeBeds} beds reported available</div>
                    </div>
                    <div className="stat-card success">
                      <div className="stat-label">Available Shelters</div>
                      <div className="stat-value">{metrics.openShelters}</div>
                      <div className="stat-hint">Currently marked open</div>
                    </div>
                    <div className="stat-card warning">
                      <div className="stat-label">Pending Hazard Reports</div>
                      <div className="stat-value">{metrics.pendingHazards}</div>
                      <div className="stat-hint">Awaiting admin review</div>
                    </div>
                    <div className="stat-card danger">
                      <div className="stat-label">Confirmed Hazards</div>
                      <div className="stat-value">{metrics.confirmedHazards}</div>
                      <div className="stat-hint">Active verified incidents</div>
                    </div>
                    <div className="stat-card danger">
                      <div className="stat-label">Active SOS Requests</div>
                      <div className="stat-value">{metrics.activeSos}</div>
                      <div className="stat-hint">{data.sosTotal} total recorded</div>
                    </div>
                    {metrics.blockedRoadsCount !== null && (
                      <div className="stat-card danger">
                        <div className="stat-label">Blocked Road Segments</div>
                        <div className="stat-value">{metrics.blockedRoadsCount}</div>
                        <div className="stat-hint">Matched on road graph</div>
                      </div>
                    )}
                  </section>

                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Live Operations Map</h2>
                        <p className="card-sub">Shelters, hazard reports, designated safe zones, blocked roads, and SOS beacons</p>
                      </div>
                    </div>
                    <CrisisMap
                      shelters={data.shelters}
                      safeZones={data.safeZones?.items || []}
                      hazards={data.hazards}
                      blockedRoads={data.blockedRoads?.items || []}
                      sosAlerts={data.sos}
                    />
                  </section>

                  <section className="two-col">
                    <div className="card">
                      <div className="card-header">
                        <h2 className="card-title">Recent Hazard Reports</h2>
                        <button type="button" className="btn btn-sm" onClick={() => setSection('hazards')}>View all</button>
                      </div>
                      {data.hazards.length === 0 ? (
                        <div className="empty-state"><strong>No hazard reports recorded</strong>All clear on current records.</div>
                      ) : (
                        <div className="table-wrap">
                          <table>
                            <thead>
                              <tr><th>Category</th><th>Severity</th><th>Status</th><th>Reported</th></tr>
                            </thead>
                            <tbody>
                              {data.hazards.slice(0, 5).map(h => (
                                <tr key={h.id}>
                                  <td>
                                    <div className="cell-main">{h.category.replace(/_/g, ' ')}</div>
                                    <div className="cell-sub">{h.description}</div>
                                  </td>
                                  <td>{severityBadge(h.severity)}</td>
                                  <td>{hazardBadge(h.status)}</td>
                                  <td className="cell-sub">{formatTime(h.created_at)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      )}
                    </div>

                    <div className="card">
                      <div className="card-header">
                        <h2 className="card-title">Recent Emergency SOS</h2>
                        <button type="button" className="btn btn-sm" onClick={() => setSection('sos')}>View all</button>
                      </div>
                      {data.sos.length === 0 ? (
                        <div className="empty-state"><strong>No SOS requests recorded</strong>Incoming SOS requests appear here immediately.</div>
                      ) : (
                        <div className="table-wrap">
                          <table>
                            <thead>
                              <tr><th>Sender</th><th>Category</th><th>Status</th><th>Received</th></tr>
                            </thead>
                            <tbody>
                              {data.sos.slice(0, 5).map(a => (
                                <tr key={a.id}>
                                  <td>
                                    <div className="cell-main">{a.sender_name || 'Citizen'}</div>
                                    <div className="cell-sub">{a.headcount} person(s)</div>
                                  </td>
                                  <td>
                                    <div className="cell-main">{a.category}</div>
                                    <div className="cell-sub">{a.notes || 'No description'}</div>
                                  </td>
                                  <td>{sosBadge(a.status)}</td>
                                  <td className="cell-sub">{formatTime(a.created_at)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      )}
                    </div>
                  </section>
                </>
              )}

              {section === 'hazards' && (
                <>
                  {mapFocus && (
                    <section className="card">
                      <div className="card-header">
                        <h2 className="card-title">Hazard Map Focus</h2>
                        <button type="button" className="btn btn-sm" onClick={() => setMapFocus(null)}>Hide map</button>
                      </div>
                      <CrisisMap
                        shelters={data.shelters}
                        safeZones={data.safeZones?.items || []}
                        hazards={data.hazards}
                        blockedRoads={data.blockedRoads?.items || []}
                        sosAlerts={data.sos}
                        focus={mapFocus}
                      />
                    </section>
                  )}

                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Hazard Verification Queue</h2>
                        <p className="card-sub">Pending reports do not affect routing until confirmed. Confirmed reports matched within 30 m affect road routes.</p>
                      </div>
                      <button type="button" className="btn btn-primary btn-sm" onClick={() => setRoadModal(true)}>
                        + Verify Hazard / Blockage
                      </button>
                    </div>

                    <div className="filter-bar" style={{ marginBottom: 16 }}>
                      <div className="tabs">
                        {[
                          ['ALL', 'All'],
                          ['PENDING', 'Pending'],
                          ['VERIFIED', 'Confirmed'],
                          ['REJECTED', 'Rejected'],
                          ['EXPIRED', 'Resolved'],
                        ].map(([key, lbl]) => (
                          <button
                            key={key}
                            type="button"
                            className={`tab-btn ${hazardFilter === key ? 'active' : ''}`}
                            onClick={() => setHazardFilter(key)}
                          >
                            {lbl}
                          </button>
                        ))}
                      </div>
                      <input
                        className="input"
                        style={{ maxWidth: 260 }}
                        placeholder="Search category, description, coords…"
                        value={hazardQuery}
                        onChange={e => setHazardQuery(e.target.value)}
                      />
                    </div>

                    {filteredHazards.length === 0 ? (
                      <div className="empty-state"><strong>No matching hazards</strong>Try adjusting the status filter or search query.</div>
                    ) : (
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Category</th>
                              <th>Location</th>
                              <th>Severity</th>
                              <th>Description</th>
                              <th>Reported Time</th>
                              <th>Status</th>
                              <th>Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {filteredHazards.map(h => (
                              <tr key={h.id}>
                                <td className="cell-main">{h.category.replace(/_/g, ' ')}</td>
                                <td className="mono">{h.latitude.toFixed(5)}, {h.longitude.toFixed(5)}</td>
                                <td>{severityBadge(h.severity)}</td>
                                <td style={{ maxWidth: 280 }}>{h.description}</td>
                                <td className="cell-sub">{formatTime(h.created_at)}</td>
                                <td>{hazardBadge(h.status)}</td>
                                <td>
                                  <div className="btn-group">
                                    <button type="button" className="btn btn-sm" onClick={() => setMapFocus({ lat: h.latitude, lon: h.longitude, zoom: 16, ts: Date.now() })}>
                                      <MapPinIcon /> Map
                                    </button>
                                    {h.status === 'PENDING' && (
                                      <>
                                        <button
                                          type="button"
                                          className="btn btn-success btn-sm"
                                          disabled={actionBusy}
                                          onClick={() => setConfirmModal({
                                            title: 'Confirm Hazard Report',
                                            message: `Confirm ${h.category.replace(/_/g, ' ')} (${h.severity}) as a verified hazard?`,
                                            confirmLabel: 'Confirm Hazard',
                                            onConfirm: async () => {
                                              const ok = await runAction(() => api(`/hazards/${h.id}/verify`, 'POST'))
                                              if (ok) setConfirmModal(null)
                                            },
                                          })}
                                        >
                                          Confirm
                                        </button>
                                        <button
                                          type="button"
                                          className="btn btn-outline-danger btn-sm"
                                          disabled={actionBusy}
                                          onClick={() => setRejectModal(h)}
                                        >
                                          Reject
                                        </button>
                                      </>
                                    )}
                                    {h.status === 'VERIFIED' && (
                                      <button
                                        type="button"
                                        className="btn btn-sm"
                                        disabled={actionBusy}
                                        onClick={() => setConfirmModal({
                                          title: 'Resolve Hazard Report',
                                          message: 'Mark this hazard as resolved / road cleared? Routing restrictions for it will be lifted.',
                                          confirmLabel: 'Resolve Hazard',
                                          onConfirm: async () => {
                                            const ok = await runAction(() => api(`/hazards/${h.id}/expire`, 'POST'))
                                            if (ok) setConfirmModal(null)
                                          },
                                        })}
                                      >
                                        Resolve
                                      </button>
                                    )}
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>
                </>
              )}

              {section === 'shelters' && (
                <>
                  {mapFocus && (
                    <section className="card">
                      <div className="card-header">
                        <h2 className="card-title">Shelter Map Location</h2>
                        <button type="button" className="btn btn-sm" onClick={() => setMapFocus(null)}>Hide map</button>
                      </div>
                      <CrisisMap shelters={data.shelters} hazards={data.hazards} focus={mapFocus} />
                    </section>
                  )}

                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Relief Shelters</h2>
                        <p className="card-sub">Changes update shelter status and inventory immediately for the Android app.</p>
                      </div>
                      <button type="button" className="btn btn-primary btn-sm" onClick={() => setShelterModal({})}>
                        + Add Shelter
                      </button>
                    </div>

                    {data.shelters.length === 0 ? (
                      <div className="empty-state"><strong>No shelters registered</strong>Add a shelter to start managing capacity.</div>
                    ) : (
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Shelter</th>
                              <th>Location</th>
                              <th>Status</th>
                              <th>Beds (Free / Total)</th>
                              <th>Food</th>
                              <th>Medical</th>
                              <th>Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {data.shelters.map(s => {
                              const beds = s.resources?.beds
                              const food = s.resources?.food
                              const med = s.resources?.medical
                              return (
                                <tr key={s.id}>
                                  <td>
                                    <div className="cell-main">{s.name}</div>
                                    <div className="cell-sub">{s.address}{s.is_demo ? ' · DEMO' : ''}</div>
                                  </td>
                                  <td className="mono">{s.latitude.toFixed(5)}, {s.longitude.toFixed(5)}</td>
                                  <td>
                                    {s.is_open
                                      ? <span className="badge badge-green">Open</span>
                                      : <span className="badge badge-gray">Closed</span>}
                                  </td>
                                  <td>{beds ? `${beds.available} / ${beds.total}` : 'Unknown'}</td>
                                  <td>{food ? `${food.available} / ${food.total}` : 'Unknown'}</td>
                                  <td>{med ? `${med.available} / ${med.total}` : 'Unknown'}</td>
                                  <td>
                                    <div className="btn-group">
                                      <button type="button" className="btn btn-sm" onClick={() => setShelterModal(s)}>Edit</button>
                                      <button
                                        type="button"
                                        className="btn btn-sm"
                                        onClick={() => setMapFocus({ lat: s.latitude, lon: s.longitude, zoom: 16, ts: Date.now() })}
                                      >
                                        <MapPinIcon /> Map
                                      </button>
                                      <button
                                        type="button"
                                        className={`btn btn-sm ${s.is_open ? 'btn-outline-danger' : 'btn-success'}`}
                                        disabled={actionBusy}
                                        onClick={() => setConfirmModal({
                                          title: s.is_open ? 'Close Relief Shelter' : 'Open Relief Shelter',
                                          message: `${s.is_open ? 'Mark' : 'Reopen'} "${s.name}" as ${s.is_open ? 'closed' : 'open'}?`,
                                          confirmLabel: s.is_open ? 'Mark Closed' : 'Mark Open',
                                          danger: s.is_open,
                                          onConfirm: async () => {
                                            const ok = await runAction(() => api(`/shelters/${s.id}/status`, 'PATCH', { is_open: !s.is_open }))
                                            if (ok) setConfirmModal(null)
                                          },
                                        })}
                                      >
                                        {s.is_open ? 'Close' : 'Open'}
                                      </button>
                                    </div>
                                  </td>
                                </tr>
                              )
                            })}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>
                </>
              )}

              {section === 'safeZones' && (
                <>
                  {mapFocus && (
                    <section className="card">
                      <div className="card-header">
                        <h2 className="card-title">Safe Zone Location</h2>
                        <button type="button" className="btn btn-sm" onClick={() => setMapFocus(null)}>Hide map</button>
                      </div>
                      <CrisisMap safeZones={data.safeZones?.items || []} shelters={data.shelters} focus={mapFocus} />
                    </section>
                  )}

                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Designated Safe Zones</h2>
                        <p className="card-sub">Only administrator-verified zones appear on the Android Safe Zones layer.</p>
                      </div>
                      <button type="button" className="btn btn-primary btn-sm" onClick={() => setSafeZoneModal(true)}>
                        + Add Safe Zone
                      </button>
                    </div>

                    {!data.safeZones?.items?.length ? (
                      <div className="empty-state"><strong>No safe zones configured</strong>Add a designated safe zone when verified open spaces are available.</div>
                    ) : (
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Name</th>
                              <th>Location &amp; Radius</th>
                              <th>Accessibility</th>
                              <th>Status</th>
                              <th>Verified</th>
                              <th>Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {data.safeZones.items.map(z => (
                              <tr key={z.id}>
                                <td>
                                  <div className="cell-main">{z.name}{z.is_demo ? ' · DEMO' : ''}</div>
                                  <div className="cell-sub">{z.description || 'No description'}</div>
                                </td>
                                <td>
                                  <div className="mono">{z.latitude.toFixed(5)}, {z.longitude.toFixed(5)}</div>
                                  <div className="cell-sub">{Math.round(z.radius_m)} m radius</div>
                                </td>
                                <td>{z.accessibility}</td>
                                <td>
                                  {z.is_active
                                    ? <span className="badge badge-green">Active</span>
                                    : <span className="badge badge-gray">Inactive</span>}
                                </td>
                                <td className="cell-sub">{formatTime(z.verified_at)}</td>
                                <td>
                                  <div className="btn-group">
                                    <button
                                      type="button"
                                      className="btn btn-sm"
                                      onClick={() => setMapFocus({ lat: z.latitude, lon: z.longitude, zoom: 16, ts: Date.now() })}
                                    >
                                      <MapPinIcon /> Map
                                    </button>
                                    {z.is_active ? (
                                      <button
                                        type="button"
                                        className="btn btn-outline-danger btn-sm"
                                        disabled={actionBusy}
                                        onClick={() => setConfirmModal({
                                          title: 'Deactivate Safe Zone',
                                          message: `Remove "${z.name}" from active citizen maps?`,
                                          confirmLabel: 'Deactivate',
                                          danger: true,
                                          onConfirm: async () => {
                                            const ok = await runAction(() => api(`/safe-zones/${z.id}`, 'DELETE'))
                                            if (ok) setConfirmModal(null)
                                          },
                                        })}
                                      >
                                        Deactivate
                                      </button>
                                    ) : (
                                      <button
                                        type="button"
                                        className="btn btn-success btn-sm"
                                        disabled={actionBusy}
                                        onClick={() => runAction(() => api(`/safe-zones/${z.id}`, 'PATCH', { is_active: true }))}
                                      >
                                        Activate
                                      </button>
                                    )}
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>
                </>
              )}

              {section === 'roads' && (
                <>
                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Confirmed Blocked &amp; Hazardous Road Segments</h2>
                        <p className="card-sub">
                          OSM road graph status:{' '}
                          {data.blockedRoads?.graph_available ? 'Loaded' : 'Unavailable'}
                        </p>
                      </div>
                      <button type="button" className="btn btn-primary btn-sm" onClick={() => setRoadModal(true)}>
                        + Verify Road Blockage
                      </button>
                    </div>

                    {!data.blockedRoads?.items?.length ? (
                      <div className="empty-state"><strong>No blocked roads matched</strong>Confirmed hazards within 30 m of an OSM road segment appear here automatically.</div>
                    ) : (
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Road Segment</th>
                              <th>Category</th>
                              <th>Severity</th>
                              <th>Status</th>
                              <th>Reason</th>
                              <th>Updated</th>
                              <th>Map</th>
                            </tr>
                          </thead>
                          <tbody>
                            {data.blockedRoads.items.map(r => (
                              <tr key={`${r.hazard_id}-${r.segment_id}`}>
                                <td className="mono">#{r.segment_id}</td>
                                <td className="cell-main">{r.category.replace(/_/g, ' ')}</td>
                                <td>{severityBadge(r.severity)}</td>
                                <td>
                                  {r.is_blocked
                                    ? <span className="badge badge-red">Blocked</span>
                                    : <span className="badge badge-orange">Hazardous</span>}
                                </td>
                                <td>{r.reason}</td>
                                <td className="cell-sub">{formatTime(r.updated_at)}</td>
                                <td>
                                  {r.coordinates?.[0] && (
                                    <button
                                      type="button"
                                      className="btn btn-sm"
                                      onClick={() => setMapFocus({ lat: r.coordinates[0][1], lon: r.coordinates[0][0], zoom: 16, ts: Date.now() })}
                                    >
                                      <MapPinIcon /> View
                                    </button>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>

                  <section className="card">
                    <h2 className="card-title" style={{ marginBottom: 12 }}>Road Network Map</h2>
                    <CrisisMap
                      blockedRoads={data.blockedRoads?.items || []}
                      hazards={data.hazards.filter(h => h.status === 'VERIFIED')}
                      shelters={data.shelters}
                      focus={mapFocus}
                    />
                  </section>
                </>
              )}

              {section === 'sos' && (
                <>
                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Emergency SOS Map</h2>
                        <p className="card-sub">Authorized administrator view of incoming SOS GPS coordinates and hazards.</p>
                      </div>
                    </div>
                    <CrisisMap
                      sosAlerts={data.sos}
                      shelters={data.shelters}
                      hazards={data.hazards}
                      blockedRoads={data.blockedRoads?.items || []}
                      focus={mapFocus}
                    />
                  </section>

                  <section className="card">
                    <div className="card-header">
                      <div>
                        <h2 className="card-title">Incoming SOS Requests ({data.sos.length})</h2>
                        <p className="card-sub">Server storage status and administrator acknowledgement controls.</p>
                      </div>
                    </div>

                    {data.sos.length === 0 ? (
                      <div className="empty-state"><strong>No emergency SOS requests</strong>Submitted SOS requests from Android users appear here immediately.</div>
                    ) : (
                      <div className="table-wrap">
                        <table>
                          <thead>
                            <tr>
                              <th>Request ID</th>
                              <th>Sender &amp; Description</th>
                              <th>GPS Location</th>
                              <th>Received Time</th>
                              <th>Status</th>
                              <th>Actions</th>
                            </tr>
                          </thead>
                          <tbody>
                            {data.sos.map(a => (
                              <tr key={a.id}>
                                <td className="mono">{a.id.slice(0, 8)}…</td>
                                <td>
                                  <div className="cell-main">{a.sender_name || a.sender_id} · {a.category} ({a.headcount} ppl)</div>
                                  <div className="cell-sub">{a.notes || 'No emergency description provided'}</div>
                                </td>
                                <td>
                                  {a.latitude == null ? (
                                    <span className="cell-sub">Location unavailable</span>
                                  ) : (
                                    <>
                                      <div className="mono">{a.latitude.toFixed(5)}, {a.longitude.toFixed(5)}</div>
                                      <div className="cell-sub">
                                        ±{a.accuracy_m ?? '?'} m
                                        {a.location_is_last_known ? ' · Last known' : ''}
                                        {a.location_stale ? ' · Stale' : ''}
                                      </div>
                                    </>
                                  )}
                                </td>
                                <td className="cell-sub">{formatTime(a.created_at)}</td>
                                <td>{sosBadge(a.status)}</td>
                                <td>
                                  <div className="btn-group">
                                    {a.latitude != null && (
                                      <button
                                        type="button"
                                        className="btn btn-sm"
                                        onClick={() => focusOnMap('sos', a.latitude, a.longitude)}
                                      >
                                        <MapPinIcon /> View Location
                                      </button>
                                    )}
                                    <button
                                      type="button"
                                      className={`btn btn-sm ${a.status === 'ACKNOWLEDGED' ? 'btn-success' : 'btn-primary'}`}
                                      disabled={actionBusy || a.status === 'RESOLVED'}
                                      onClick={() => setConfirmModal({
                                        title: a.status === 'ACKNOWLEDGED' ? 'Resolve SOS Request' : 'Acknowledge SOS Request',
                                        message: a.status === 'ACKNOWLEDGED'
                                          ? 'Mark this SOS alert as resolved?'
                                          : 'Record administrator acknowledgement for this SOS request?',
                                        confirmLabel: a.status === 'ACKNOWLEDGED' ? 'Mark Resolved' : 'Acknowledge',
                                        onConfirm: async () => {
                                          const action = a.status === 'ACKNOWLEDGED' ? 'resolve' : 'acknowledge'
                                          const ok = await runAction(() => api(`/sos/${a.id}/${action}`, 'POST'))
                                          if (ok) setConfirmModal(null)
                                        },
                                      })}
                                    >
                                      {a.status === 'ACKNOWLEDGED' ? 'Resolve' : a.status === 'RESOLVED' ? 'Resolved' : 'Acknowledge'}
                                    </button>
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>

                  {data.community && (
                    <section className="card">
                      <div className="card-header">
                        <div>
                          <h2 className="card-title">Community Emergency Response</h2>
                          <p className="card-sub">
                            Push service: {data.community.push_configured ? 'Firebase Admin configured' : 'Credentials not configured on server'}
                          </p>
                        </div>
                        <button
                          type="button"
                          className="btn btn-sm"
                          disabled={actionBusy}
                          onClick={() => runAction(() => api('/community/admin/dispatch-retries', 'POST'))}
                        >
                          Retry Pending Pushes
                        </button>
                      </div>

                      {data.community.active_events.length === 0 ? (
                        <div className="empty-state"><strong>No active community events</strong>Nearby responder alerts will appear here when triggered.</div>
                      ) : (
                        <div className="table-wrap">
                          <table>
                            <thead>
                              <tr>
                                <th>Event</th>
                                <th>Lifecycle</th>
                                <th>Notifications</th>
                                <th>Responders</th>
                                <th>Action</th>
                              </tr>
                            </thead>
                            <tbody>
                              {data.community.active_events.map(ev => (
                                <tr key={ev.event_id}>
                                  <td>
                                    <div className="cell-main">{ev.sender_name || ev.sos_id}</div>
                                    <div className="cell-sub">{ev.category} · Created {formatTime(ev.created_at)}</div>
                                  </td>
                                  <td><span className="badge badge-blue">{ev.lifecycle_status}</span></td>
                                  <td className="cell-sub">
                                    {ev.eligible_count} eligible · {ev.sent_count} sent · {ev.confirmed_delivery_count} confirmed
                                  </td>
                                  <td>{ev.accepted_responders_count}</td>
                                  <td>
                                    <button
                                      type="button"
                                      className="btn btn-sm btn-success"
                                      disabled={actionBusy}
                                      onClick={() => setConfirmModal({
                                        title: 'Resolve Community Event',
                                        message: 'Resolve this active community emergency event?',
                                        confirmLabel: 'Resolve',
                                        onConfirm: async () => {
                                          const ok = await runAction(() => api(`/community/sos/${ev.sos_id}/resolve`, 'POST'))
                                          if (ok) setConfirmModal(null)
                                        },
                                      })}
                                    >
                                      Resolve
                                    </button>
                                  </td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      )}
                    </section>
                  )}
                </>
              )}

              {section === 'settings' && (
                <section className="two-col">
                  <div className="card">
                    <h2 className="card-title" style={{ marginBottom: 14 }}>Administrator Account</h2>
                    <div className="form-group">
                      <div className="stat-label">Name</div>
                      <div className="cell-main">{adminUser.full_name}</div>
                    </div>
                    <div className="form-group">
                      <div className="stat-label">Email</div>
                      <div className="cell-main">{adminUser.email}</div>
                    </div>
                    <div className="form-group">
                      <div className="stat-label">Role</div>
                      <span className="badge badge-blue">{adminUser.role}</span>
                    </div>
                    <button
                      type="button"
                      className="btn btn-outline-danger"
                      onClick={() => {
                        clearAuthToken()
                        setAdminUser(null)
                        setData(null)
                      }}
                    >
                      <LogoutIcon /> Sign Out
                    </button>
                  </div>

                  <div className="card">
                    <h2 className="card-title" style={{ marginBottom: 14 }}>Operations Console Settings</h2>
                    <div className="form-group">
                      <label className="form-label" htmlFor="poll-select">Auto-Refresh Interval</label>
                      <select
                        id="poll-select"
                        className="select"
                        value={pollMs}
                        onChange={e => setPollMs(Number(e.target.value))}
                      >
                        <option value={15000}>Every 15 seconds</option>
                        <option value={30000}>Every 30 seconds</option>
                        <option value={60000}>Every 60 seconds</option>
                        <option value={0}>Manual refresh only</option>
                      </select>
                    </div>
                    <div className="form-group">
                      <div className="stat-label">Routing Road Graph</div>
                      <span className={`badge ${data.routeStatus?.status === 'available' ? 'badge-green' : 'badge-orange'}`}>
                        {data.routeStatus?.status === 'available' ? 'Available' : 'Unavailable'}
                      </span>
                    </div>
                    {data.community && (
                      <div className="form-group">
                        <div className="stat-label">Community Push Notifications</div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: 10, marginTop: 4, flexWrap: 'wrap' }}>
                          <span className={`badge ${data.community.push_configured ? 'badge-green' : 'badge-gray'}`}>
                            {data.community.push_configured ? 'Configured' : 'Not Configured'}
                          </span>
                          <button
                            type="button"
                            className="btn btn-sm"
                            disabled={actionBusy}
                            onClick={() => runAction(() => api('/community/admin/dispatch-retries', 'POST'))}
                          >
                            Retry Pending Pushes
                          </button>
                        </div>
                      </div>
                    )}
                  </div>
                </section>
              )}
            </>
          )}
        </main>
      </div>

      {shelterModal && (
        <ShelterFormModal
          shelter={shelterModal}
          busy={actionBusy}
          onClose={() => setShelterModal(null)}
          onSave={async payload => {
            const ok = await runAction(async () => {
              const id = payload.id || (await api('/shelters', 'POST', payload.details)).id
              if (Object.keys(payload.stock).length) {
                await api(`/shelters/${id}/resources`, 'PATCH', {
                  expected_version: payload.resourceVersion,
                  ...payload.stock,
                })
              }
              if (payload.id) await api('/shelters/' + id, 'PATCH', payload.details)
              await api(`/shelters/${id}/status`, 'PATCH', { is_open: payload.isOpen })
            })
            if (ok) setShelterModal(null)
          }}
        />
      )}

      {safeZoneModal && (
        <SafeZoneFormModal
          busy={actionBusy}
          onClose={() => setSafeZoneModal(false)}
          onSave={async body => {
            const ok = await runAction(() => api('/safe-zones', 'POST', body))
            if (ok) setSafeZoneModal(false)
          }}
        />
      )}

      {roadModal && (
        <RoadBlockFormModal
          busy={actionBusy}
          onClose={() => setRoadModal(false)}
          onSave={async body => {
            const ok = await runAction(async () => {
              const created = await api('/hazards', 'POST', body)
              await api(`/hazards/${created.id}/verify`, 'POST')
            })
            if (ok) setRoadModal(false)
          }}
        />
      )}

      {rejectModal && (
        <RejectHazardModal
          hazard={rejectModal}
          busy={actionBusy}
          onCancel={() => setRejectModal(null)}
          onSubmit={async reason => {
            const ok = await runAction(() => api(`/hazards/${rejectModal.id}/reject`, 'POST', { reason }))
            if (ok) setRejectModal(null)
          }}
        />
      )}

      {confirmModal && (
        <ConfirmDialog
          title={confirmModal.title}
          message={confirmModal.message}
          confirmLabel={confirmModal.confirmLabel}
          danger={confirmModal.danger}
          busy={actionBusy}
          onCancel={() => setConfirmModal(null)}
          onConfirm={confirmModal.onConfirm}
        />
      )}
    </div>
  )
}

createRoot(document.getElementById('root')).render(<App />)
