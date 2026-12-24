import { createContext, useContext, useState, useEffect, useCallback } from 'react'
import { useAuth } from './AuthContext'
import { cartApi } from '../api/cart'

const CartContext = createContext(null)

export function CartProvider({ children }) {
  const { isAuthenticated } = useAuth()
  const [cart, setCart] = useState(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  const fetchCart = useCallback(async () => {
    setError('')
    if (!isAuthenticated) {
      setCart(null)
      return
    }
    setLoading(true)
    try {
      setCart(await cartApi.getCart())
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }, [isAuthenticated])

  useEffect(() => {
    fetchCart()
  }, [fetchCart])

  // Throws on failure so the page that adds the product can show the reason.
  const addToCart = async (product) => {
    setCart(await cartApi.addToCart(product.id, 1))
  }

  const change = async (action) => {
    setError('')
    try {
      setCart(await action())
    } catch (err) {
      setError(err.message)
    }
  }

  const updateQuantity = (itemId, quantity) => change(() => cartApi.updateQuantity(itemId, quantity))
  const removeItem = (itemId) => change(() => cartApi.removeItem(itemId))
  const clearCart = () => change(async () => {
    await cartApi.clearCart()
    return cartApi.getCart()
  })

  const cartCount = cart?.totalItems || 0

  return (
    <CartContext.Provider value={{ cart, loading, error, cartCount, addToCart, updateQuantity, removeItem, clearCart, fetchCart }}>
      {children}
    </CartContext.Provider>
  )
}

export const useCart = () => {
  const context = useContext(CartContext)
  if (!context) throw new Error('useCart must be used within CartProvider')
  return context
}
