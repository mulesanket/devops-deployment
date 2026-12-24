import { api } from './client'

export const productApi = {
  getAllProducts: () => api.get('/products'),
  getProductById: (id) => api.get(`/products/${id}`),
  getProductsByCategory: (categoryId) => api.get(`/products/category/${categoryId}`),
  searchProducts: (keyword) => api.get(`/products/search?keyword=${encodeURIComponent(keyword)}`),
  getAllCategories: () => api.get('/categories'),
}
