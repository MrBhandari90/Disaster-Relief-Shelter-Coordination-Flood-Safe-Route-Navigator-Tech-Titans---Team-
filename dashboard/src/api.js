let token = null // Kept in memory only; page reload ends session safely.

export function setAuthToken(value) {
  token = value
}

export function clearAuthToken() {
  token = null
}

export function hasAuthToken() {
  return Boolean(token)
}

export class ApiError extends Error {
  constructor(message, { status = 0, isNetwork = false } = {}) {
    super(message)
    this.status = status
    this.isNetwork = isNetwork
  }
}

export async function api(path, method = 'GET', body) {
  let response
  try {
    response = await fetch('/api/v1' + path, {
      method,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: 'Bearer ' + token } : {}),
      },
    })
  } catch {
    throw new ApiError('Unable to reach server. Check network or tunnel status.', {
      status: 0,
      isNetwork: true,
    })
  }

  const data = await response.json().catch(() => ({}))
  if (!response.ok) {
    const detail = Array.isArray(data.detail)
      ? data.detail.map(d => `${d.loc?.at(-1) ?? 'field'}: ${d.msg}`).join('; ')
      : data.detail || `Request failed (${response.status})`
    throw new ApiError(detail, { status: response.status, isNetwork: false })
  }
  return data
}

export function formatTime(value) {
  if (!value) return '—'
  const iso = /Z|[+-]\d{2}:?\d{2}$/.test(value) ? value : value + 'Z'
  const parsed = new Date(iso)
  return Number.isNaN(parsed.getTime()) ? '—' : parsed.toLocaleString()
}

