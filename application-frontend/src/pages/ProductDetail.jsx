import { useState, useEffect } from 'react'
import { useParams, Link, useNavigate } from 'react-router-dom'
import { productApi } from '../api/products'
import { useAuth } from '../context/AuthContext'
import { useCart } from '../context/CartContext'

function ProductDetail() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { isAuthenticated } = useAuth()
  const { addToCart } = useCart()
  const [product, setProduct] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [adding, setAdding] = useState(false)
  const [cartMessage, setCartMessage] = useState(null)

  useEffect(() => {
    loadProduct()
  }, [id])

  const loadProduct = async () => {
    setLoading(true)
    setError('')
    setCartMessage(null)
    try {
      const data = await productApi.getProductById(id)
      setProduct(data)
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  const handleAddToCart = async () => {
    if (!isAuthenticated) {
      navigate('/login')
      return
    }
    setAdding(true)
    setCartMessage(null)
    try {
      await addToCart(product)
      setCartMessage({ ok: true, text: 'Added to your cart' })
    } catch (err) {
      setCartMessage({ ok: false, text: err.message })
    } finally {
      setAdding(false)
    }
  }

  if (loading) return <div className="loading-page">Loading...</div>
  if (error) return <div className="error-page">{error}</div>
  if (!product) return <div className="error-page">Product not found</div>

  return (
    <div className="product-detail-page">
      <div className="product-detail-container">
        <div className="product-detail-image">
          <img src={product.imageUrl || '/images/products/placeholder.svg'} alt={product.name} />
        </div>
        <div className="product-detail-info">
          <Link to="/products" className="back-link">← Back to Products</Link>
          <span className="product-detail-category">{product.categoryName}</span>
          <h1>{product.name}</h1>
          <p className="product-detail-desc">{product.description}</p>
          <div className="product-detail-price">${product.price}</div>
          <div className="product-detail-stock">
            {product.stock > 0 ? (
              <span className="in-stock">✓ In Stock ({product.stock} available)</span>
            ) : (
              <span className="out-stock">✗ Out of Stock</span>
            )}
          </div>          <button
            className="btn-add-cart"
            disabled={product.stock === 0 || adding}
            onClick={handleAddToCart}
          >
            {adding ? 'Adding...' : product.stock > 0 ? 'Add to Cart' : 'Out of Stock'}
          </button>
          {cartMessage && (
            <p role="status" className={cartMessage.ok ? 'in-stock' : 'out-stock'}>{cartMessage.text}</p>
          )}
        </div>
      </div>
    </div>
  )
}

export default ProductDetail
