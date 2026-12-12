import { useEffect, useRef, useState } from 'react'
import L from 'leaflet'
import { formatTime } from '../api'

const esc = value => String(value ?? '').replace(/[&<>"']/g, ch => ({
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;',
}[ch]))

export default function CrisisMap({
  shelters = [],
  safeZones = [],
  hazards = [],
  blockedRoads = [],
  sosAlerts = [],
  focus = null,
}) {
  const hostRef = useRef(null)
  const mapRef = useRef(null)
  const layersRef = useRef({})
  const [visible, setVisible] = useState({
    shelters: true,
    safeZones: true,
    hazards: true,
    roads: true,
    sos: true,
  })

  useEffect(() => {
    if (!hostRef.current || mapRef.current) return
    const map = L.map(hostRef.current).setView([15.36, 75.13], 12)
    L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map)
    layersRef.current = {
      safeZones: L.layerGroup().addTo(map),
      roads: L.layerGroup().addTo(map),
      shelters: L.layerGroup().addTo(map),
      hazards: L.layerGroup().addTo(map),
      sos: L.layerGroup().addTo(map),
    }
    mapRef.current = map
    return () => {
      map.remove()
      mapRef.current = null
      layersRef.current = {}
    }
  }, [])

  useEffect(() => {
    const map = mapRef.current
    const groups = layersRef.current
    if (!map || !groups.shelters) return

    Object.values(groups).forEach(g => g.clearLayers())
    const bounds = []

    if (visible.safeZones) {
      safeZones.filter(z => z.is_active && z.is_verified).forEach(z => {
        L.circle([z.latitude, z.longitude], {
          radius: z.radius_m || 150,
          color: '#16A34A',
          weight: 2,
          fillColor: '#16A34A',
          fillOpacity: 0.14,
        }).bindPopup(
          `<b>${esc(z.name)}</b> (Verified Safe Zone)<br/>${esc(z.description || 'Open safe area')}<br/>` +
          `<small>Radius: ${Math.round(z.radius_m || 150)} m · ${esc(z.accessibility)}</small>`
        ).addTo(groups.safeZones)
        bounds.push([z.latitude, z.longitude])
      })
    }

    if (visible.roads) {
      blockedRoads.forEach(road => {
        if (!Array.isArray(road.coordinates) || road.coordinates.length < 2) return
        const latlngs = road.coordinates.map(c => [c[1], c[0]])
        L.polyline(latlngs, {
          color: road.is_blocked ? '#DC2626' : '#D97706',
          weight: road.is_blocked ? 6 : 4,
          opacity: 0.85,
          dashArray: road.is_blocked ? null : '6 6',
        }).bindPopup(
          `<b>${road.is_blocked ? 'Confirmed Blocked Road' : 'Hazardous Road Segment'}</b><br/>` +
          `${esc(road.category)} · ${esc(road.severity)}<br/>${esc(road.reason)}`
        ).addTo(groups.roads)
        latlngs.forEach(p => bounds.push(p))
      })
    }

    if (visible.shelters) {
      shelters.filter(s => s.latitude != null && s.longitude != null).forEach(s => {
        const beds = s.resources?.beds
        const color = !s.is_open ? '#6B7280' : '#16A34A'
        L.circleMarker([s.latitude, s.longitude], {
          radius: 7,
          color: '#111827',
          weight: 1.5,
          fillColor: color,
          fillOpacity: 0.92,
        }).bindPopup(
          `<b>${esc(s.name)}</b> (${s.is_open ? 'Open' : 'Closed'})<br/>` +
          `${esc(s.address)}<br/>Beds: ${beds ? `${beds.available}/${beds.total}` : 'Unknown'}`
        ).addTo(groups.shelters)
        bounds.push([s.latitude, s.longitude])
      })
    }

    if (visible.hazards) {
      hazards.filter(h => h.status === 'PENDING' || h.status === 'VERIFIED').forEach(h => {
        const confirmed = h.status === 'VERIFIED'
        L.circleMarker([h.latitude, h.longitude], {
          radius: 7,
          color: '#FFFFFF',
          weight: 2,
          fillColor: confirmed ? '#DC2626' : '#D97706',
          fillOpacity: 0.95,
        }).bindPopup(
          `<b>${esc(h.category)} · ${esc(h.severity)}</b><br/>` +
          `Status: ${confirmed ? 'Confirmed' : 'Pending (unverified)'}<br/>` +
          `${esc(h.description)}<br/><small>Reported: ${esc(formatTime(h.created_at))}</small>`
        ).addTo(groups.hazards)
        bounds.push([h.latitude, h.longitude])
      })
    }

    if (visible.sos) {
      sosAlerts.filter(a => a.latitude != null && a.longitude != null).forEach(a => {
        L.circleMarker([a.latitude, a.longitude], {
          radius: 9,
          color: '#111827',
          weight: 2,
          fillColor: a.status === 'ACKNOWLEDGED' ? '#D97706' : '#DC2626',
          fillOpacity: 0.95,
        }).bindPopup(
          `<b>SOS · ${esc(a.sender_name || a.sender_id)}</b><br/>` +
          `${esc(a.category)} · ${a.headcount} person(s) · ${esc(a.status)}<br/>` +
          `${esc(a.notes || 'No description')}<br/><small>${esc(formatTime(a.created_at))}</small>`
        ).addTo(groups.sos)
        bounds.push([a.latitude, a.longitude])
      })
    }

    if (focus?.lat != null && focus?.lon != null) {
      map.setView([focus.lat, focus.lon], focus.zoom || 16)
    } else if (bounds.length === 1) {
      map.setView(bounds[0], 14)
    } else if (bounds.length > 1 && !focus?.skipFit) {
      map.fitBounds(bounds, { padding: [36, 36], maxZoom: 15 })
    }
  }, [shelters, safeZones, hazards, blockedRoads, sosAlerts, visible, focus])

  const toggle = key => setVisible(prev => ({ ...prev, [key]: !prev[key] }))

  return (
    <div>
      <div className="btn-group" style={{ marginBottom: 12 }}>
        <button type="button" className={`btn btn-sm ${visible.shelters ? 'btn-primary' : ''}`} onClick={() => toggle('shelters')}>Shelters</button>
        <button type="button" className={`btn btn-sm ${visible.hazards ? 'btn-primary' : ''}`} onClick={() => toggle('hazards')}>Hazards</button>
        <button type="button" className={`btn btn-sm ${visible.roads ? 'btn-primary' : ''}`} onClick={() => toggle('roads')}>Blocked Roads</button>
        <button type="button" className={`btn btn-sm ${visible.safeZones ? 'btn-primary' : ''}`} onClick={() => toggle('safeZones')}>Safe Zones</button>
        <button type="button" className={`btn btn-sm ${visible.sos ? 'btn-primary' : ''}`} onClick={() => toggle('sos')}>SOS Alerts</button>
      </div>
      <div ref={hostRef} className="map-box" />
      <div className="map-legend">
        <span className="legend-item"><span className="legend-swatch" style={{ background: '#16A34A' }} /> Open Shelter / Safe Zone</span>
        <span className="legend-item"><span className="legend-swatch" style={{ background: '#6B7280' }} /> Closed Shelter</span>
        <span className="legend-item"><span className="legend-swatch" style={{ background: '#D97706' }} /> Pending Hazard / Ack SOS</span>
        <span className="legend-item"><span className="legend-swatch" style={{ background: '#DC2626' }} /> Confirmed Hazard / Active SOS</span>
        <span className="legend-item"><span className="legend-line" style={{ background: '#DC2626' }} /> Blocked Road</span>
      </div>
    </div>
  )
}

