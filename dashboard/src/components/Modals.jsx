import { useState } from 'react'

export function Modal({ title, onClose, children }) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" onClick={e => { if (e.target === e.currentTarget) onClose() }}>
      <div className="modal-card">
        <div className="modal-header">
          <h3>{title}</h3>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onClose} aria-label="Close modal">✕</button>
        </div>
        {children}
      </div>
    </div>
  )
}

export function ConfirmDialog({ title, message, confirmLabel = 'Confirm', danger = false, onConfirm, onCancel, busy }) {
  return (
    <Modal title={title} onClose={onCancel}>
      <p style={{ margin: '0 0 12px', color: 'var(--text-secondary)' }}>{message}</p>
      <div className="modal-actions">
        <button type="button" className="btn" onClick={onCancel} disabled={busy}>Cancel</button>
        <button
          type="button"
          className={`btn ${danger ? 'btn-primary' : 'btn-success'}`}
          onClick={onConfirm}
          disabled={busy}
        >
          {busy ? 'Saving…' : confirmLabel}
        </button>
      </div>
    </Modal>
  )
}

export function RejectHazardModal({ hazard, onSubmit, onCancel, busy }) {
  const [reason, setReason] = useState('')
  const valid = reason.trim().length >= 3

  return (
    <Modal title="Reject Hazard Report" onClose={onCancel}>
      <p style={{ margin: '0 0 12px', color: 'var(--text-secondary)' }}>
        Rejecting <b>{hazard.category}</b> at {hazard.latitude.toFixed(5)}, {hazard.longitude.toFixed(5)}.
      </p>
      <form onSubmit={e => { e.preventDefault(); if (valid) onSubmit(reason.trim()) }}>
        <div className="form-group">
          <label className="form-label" htmlFor="reject-reason">Reason (minimum 3 characters)</label>
          <input
            id="reject-reason"
            className="input"
            required
            minLength={3}
            maxLength={500}
            value={reason}
            onChange={e => setReason(e.target.value)}
            placeholder="e.g. Duplicate report or road verified clear"
          />
        </div>
        <div className="modal-actions">
          <button type="button" className="btn" onClick={onCancel} disabled={busy}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={busy || !valid}>
            {busy ? 'Rejecting…' : 'Confirm Rejection'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

export function ShelterFormModal({ shelter, onSave, onClose, busy }) {
  const res = shelter?.resources || {}
  const [f, set] = useState({
    name: shelter?.name ?? '',
    address: shelter?.address ?? '',
    latitude: shelter?.latitude ?? '',
    longitude: shelter?.longitude ?? '',
    is_open: Boolean(shelter?.is_open),
    beds_total: res.beds?.total ?? '',
    beds_occupied: res.beds ? res.beds.total - res.beds.available : '',
    food_available: res.food?.available ?? '',
    food_total: res.food?.total ?? '',
    medical_available: res.medical?.available ?? '',
    medical_total: res.medical?.total ?? '',
  })

  const submit = e => {
    e.preventDefault()
    const details = {
      name: f.name.trim(),
      address: f.address.trim(),
      latitude: Number(f.latitude),
      longitude: Number(f.longitude),
    }
    const stock = {}
    if (f.beds_total !== '' && f.beds_occupied !== '') {
      stock.beds = { total: Number(f.beds_total), available: Number(f.beds_total) - Number(f.beds_occupied) }
    }
    if (f.food_available !== '' && f.food_total !== '') {
      stock.food = { total: Number(f.food_total), available: Number(f.food_available) }
    }
    if (f.medical_available !== '' && f.medical_total !== '') {
      stock.medical = { total: Number(f.medical_total), available: Number(f.medical_available) }
    }
    onSave({ id: shelter?.id, resourceVersion: shelter?.resource_version || 0, details, stock, isOpen: f.is_open })
  }

  return (
    <Modal title={shelter?.id ? 'Edit Relief Shelter' : 'Add Relief Shelter'} onClose={onClose}>
      <form onSubmit={submit}>
        <div className="form-group">
          <label className="form-label">Shelter Name</label>
          <input className="input" required value={f.name} onChange={e => set({ ...f, name: e.target.value })} />
        </div>
        <div className="form-group">
          <label className="form-label">Address</label>
          <input className="input" required value={f.address} onChange={e => set({ ...f, address: e.target.value })} />
        </div>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Latitude</label>
            <input className="input" type="number" step="any" required value={f.latitude} onChange={e => set({ ...f, latitude: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Longitude</label>
            <input className="input" type="number" step="any" required value={f.longitude} onChange={e => set({ ...f, longitude: e.target.value })} />
          </div>
        </div>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Total Beds</label>
            <input className="input" type="number" min="0" value={f.beds_total} onChange={e => set({ ...f, beds_total: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Occupied Beds</label>
            <input className="input" type="number" min="0" value={f.beds_occupied} onChange={e => set({ ...f, beds_occupied: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Food Available</label>
            <input className="input" type="number" min="0" value={f.food_available} onChange={e => set({ ...f, food_available: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Food Total</label>
            <input className="input" type="number" min="0" value={f.food_total} onChange={e => set({ ...f, food_total: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Medical Available</label>
            <input className="input" type="number" min="0" value={f.medical_available} onChange={e => set({ ...f, medical_available: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Medical Total</label>
            <input className="input" type="number" min="0" value={f.medical_total} onChange={e => set({ ...f, medical_total: e.target.value })} />
          </div>
        </div>
        <label className="checkbox-row">
          <input type="checkbox" checked={f.is_open} onChange={e => set({ ...f, is_open: e.target.checked })} />
          Shelter is currently open and accepting evacuees
        </label>
        <div className="modal-actions">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? 'Saving…' : 'Save Shelter'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

export function SafeZoneFormModal({ onSave, onClose, busy }) {
  const [f, set] = useState({
    name: '',
    description: '',
    latitude: '',
    longitude: '',
    radius_m: 150,
    accessibility: 'Open public area',
    is_demo: false,
  })

  const submit = e => {
    e.preventDefault()
    onSave({
      name: f.name.trim(),
      description: f.description.trim(),
      latitude: Number(f.latitude),
      longitude: Number(f.longitude),
      radius_m: Number(f.radius_m) || 150,
      accessibility: f.accessibility.trim(),
      is_demo: Boolean(f.is_demo),
    })
  }

  return (
    <Modal title="Designate Verified Safe Zone" onClose={onClose}>
      <form onSubmit={submit}>
        <div className="form-group">
          <label className="form-label">Zone Name</label>
          <input className="input" required value={f.name} onChange={e => set({ ...f, name: e.target.value })} />
        </div>
        <div className="form-group">
          <label className="form-label">Description</label>
          <input className="input" value={f.description} onChange={e => set({ ...f, description: e.target.value })} />
        </div>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Latitude</label>
            <input className="input" type="number" step="any" required value={f.latitude} onChange={e => set({ ...f, latitude: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Longitude</label>
            <input className="input" type="number" step="any" required value={f.longitude} onChange={e => set({ ...f, longitude: e.target.value })} />
          </div>
        </div>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Radius (metres)</label>
            <input className="input" type="number" min="25" max="5000" value={f.radius_m} onChange={e => set({ ...f, radius_m: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Accessibility</label>
            <input className="input" value={f.accessibility} onChange={e => set({ ...f, accessibility: e.target.value })} />
          </div>
        </div>
        <label className="checkbox-row">
          <input type="checkbox" checked={f.is_demo} onChange={e => set({ ...f, is_demo: e.target.checked })} />
          Mark as demonstration data
        </label>
        <div className="modal-actions">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? 'Publishing…' : 'Publish Safe Zone'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

export function RoadBlockFormModal({ onSave, onClose, busy }) {
  const [f, set] = useState({
    category: 'ROAD_BLOCKAGE',
    severity: 'CRITICAL',
    latitude: '',
    longitude: '',
    description: 'Road completely blocked',
  })

  const submit = e => {
    e.preventDefault()
    onSave({
      category: f.category,
      severity: f.severity,
      latitude: Number(f.latitude),
      longitude: Number(f.longitude),
      description: f.description.trim(),
    })
  }

  return (
    <Modal title="Publish Verified Road Blockage" onClose={onClose}>
      <form onSubmit={submit}>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Category</label>
            <select className="select" value={f.category} onChange={e => set({ ...f, category: e.target.value })}>
              <option value="ROAD_BLOCKAGE">Road Blockage</option>
              <option value="FLOOD">Flood</option>
              <option value="BRIDGE_DAMAGE">Bridge Damage</option>
              <option value="LANDSLIDE">Landslide</option>
              <option value="FALLEN_TREE">Fallen Tree</option>
              <option value="ELECTRICAL_HAZARD">Electrical Hazard</option>
              <option value="DAMAGED_BUILDING">Damaged Building</option>
            </select>
          </div>
          <div className="form-group">
            <label className="form-label">Severity</label>
            <select className="select" value={f.severity} onChange={e => set({ ...f, severity: e.target.value })}>
              <option value="CRITICAL">Critical</option>
              <option value="HIGH">High</option>
              <option value="MODERATE">Moderate</option>
              <option value="LOW">Low</option>
            </select>
          </div>
        </div>
        <div className="form-grid">
          <div className="form-group">
            <label className="form-label">Latitude</label>
            <input className="input" type="number" step="any" required value={f.latitude} onChange={e => set({ ...f, latitude: e.target.value })} />
          </div>
          <div className="form-group">
            <label className="form-label">Longitude</label>
            <input className="input" type="number" step="any" required value={f.longitude} onChange={e => set({ ...f, longitude: e.target.value })} />
          </div>
        </div>
        <div className="form-group">
          <label className="form-label">Reason / Description</label>
          <input className="input" required minLength={5} value={f.description} onChange={e => set({ ...f, description: e.target.value })} />
        </div>
        <div className="modal-actions">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Cancel</button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? 'Publishing…' : 'Verify Road Blockage'}
          </button>
        </div>
      </form>
    </Modal>
  )
}

