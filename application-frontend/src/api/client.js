const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api'

// Sent when the server rejects a stored token. AuthContext listens and logs the user out.
export const SESSION_EXPIRED_EVENT = 'shopease:session-expired'

async function request(endpoint, options = {}) {
  // Login and signup must not send an old token.
  const token = endpoint.startsWith('/auth/') ? null : localStorage.getItem('token')

  let response
  try {
    response = await fetch(`${API_BASE}${endpoint}`, {
      ...options,
      headers: {
        ...(options.body && { 'Content-Type': 'application/json' }),
        ...(token && { Authorization: `Bearer ${token}` }),
      },
    })
  } catch {
    throw new Error('Could not reach the server. Please check your connection.')
  }

  // Gateways can return empty or HTML error pages, so don't assume JSON.
  const data = await response.json().catch(() => null)

  if (response.status === 401 && token) {
    window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT))
    throw new Error('Your session has expired. Please log in again.')
  }
  if (!response.ok || data === null) {
    throw new Error(data?.message || 'Something went wrong. Please try again.')
  }
  return data
}

export const api = {
  get: (endpoint) => request(endpoint),
  post: (endpoint, body) => request(endpoint, { method: 'POST', body: JSON.stringify(body) }),
  put: (endpoint, body) => request(endpoint, { method: 'PUT', ...(body && { body: JSON.stringify(body) }) }),
  delete: (endpoint) => request(endpoint, { method: 'DELETE' }),
}
