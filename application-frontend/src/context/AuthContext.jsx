import { createContext, useCallback, useContext, useEffect, useState } from 'react'
import { SESSION_EXPIRED_EVENT } from '../api/client'

const AuthContext = createContext(null)

const NO_SESSION = { user: null, token: null }

function loadSession() {
  try {
    const token = localStorage.getItem('token')
    const user = JSON.parse(localStorage.getItem('user'))
    return token && user ? { user, token } : NO_SESSION
  } catch {
    return NO_SESSION
  }
}

export function AuthProvider({ children }) {
  // Read on the first render, so a refresh doesn't briefly show "Please log in".
  const [session, setSession] = useState(loadSession)

  const login = (user, token) => {
    localStorage.setItem('token', token)
    localStorage.setItem('user', JSON.stringify(user))
    setSession({ user, token })
  }

  const logout = useCallback(() => {
    localStorage.removeItem('token')
    localStorage.removeItem('user')
    setSession(NO_SESSION)
  }, [])

  useEffect(() => {
    window.addEventListener(SESSION_EXPIRED_EVENT, logout)
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, logout)
  }, [logout])

  return (
    <AuthContext.Provider value={{ ...session, isAuthenticated: !!session.token, login, logout }}>
      {children}
    </AuthContext.Provider>
  )
}

export const useAuth = () => {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used within AuthProvider')
  return context
}
