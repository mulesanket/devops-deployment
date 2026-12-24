import { Link } from 'react-router-dom'

function NotFound() {
  return (
    <div className="cart-page">
      <div className="cart-empty">
        <h2>Page not found</h2>
        <p>The page you're looking for doesn't exist.</p>
        <Link to="/" className="btn-hero">Go Home</Link>
      </div>
    </div>
  )
}

export default NotFound
