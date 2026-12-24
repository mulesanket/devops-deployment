import { api } from './client'

export const orderApi = {
  placeOrder: (shippingDetails) => api.post('/orders', shippingDetails),
  getOrders: () => api.get('/orders'),
  getOrderById: (id) => api.get(`/orders/${id}`),
  cancelOrder: (id) => api.put(`/orders/${id}/cancel`),
}
