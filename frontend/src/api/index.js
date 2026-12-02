import http from './http'

/** 认证：/api/auth */
export const authApi = {
  login: (payload) => http.post('/auth/login', payload),
  register: (payload) => http.post('/auth/register', payload),
  me: () => http.get('/auth/me'),
  logout: (refreshToken) => http.post('/auth/logout', { refreshToken })
}

/** 查票：/api/ticket */
export const ticketApi = {
  stations: () => http.get('/ticket/stations'),
  search: ({ fromStation, toStation, travelDate }) =>
    http.get('/ticket/search', { params: { fromStation, toStation, travelDate } }),
  remain: ({ trainNo, travelDate, fromSeq, toSeq, seatNo }) =>
    http.get('/ticket/remain', { params: { trainNo, travelDate, fromSeq, toSeq, seatNo } })
}

/** 订单：/api/orders */
export const orderApi = {
  create: (payload) => http.post('/orders', payload),
  detail: (orderNo) => http.get(`/orders/${orderNo}`),
  my: () => http.get('/orders/my'),
  cancel: (orderNo) => http.post(`/orders/${orderNo}/cancel`),
  refund: (orderNo, reason) => http.post(`/orders/${orderNo}/refund`, null, { params: { reason } }),
  refundStatus: (orderNo) => http.get(`/orders/${orderNo}/refund`),
  preheat: ({ trainNo, travelDate, seatNo }) =>
    http.post('/orders/preheat', null, { params: { trainNo, travelDate, seatNo } })
}

/** 支付：/api/pay（模拟渠道） */
export const payApi = {
  prepay: (orderNo) => http.post('/pay/prepay', null, { params: { orderNo } }),
  confirm: (payToken) => http.post('/pay/mock/confirm', null, { params: { payToken } }),
  status: (orderNo) => http.get(`/pay/status/${orderNo}`)
}

/** 乘车人：/api/passengers */
export const passengerApi = {
  list: () => http.get('/passengers'),
  create: (payload) => http.post('/passengers', payload),
  update: (id, payload) => http.put(`/passengers/${id}`, payload),
  remove: (id) => http.delete(`/passengers/${id}`)
}

/** 班次实例窗口（ADMIN）：/api/instances */
export const instanceApi = {
  window: (trainNo, days = 7) => http.get('/instances/window', { params: { trainNo, days } }),
  ensure: (days = 7) => http.post('/instances/ensure', null, { params: { days } }),
  preheat: (instanceNo) => http.post(`/instances/${encodeURIComponent(instanceNo)}/preheat`),
  cleanup: (delayDays = 2) => http.post('/instances/cleanup', null, { params: { delayDays } })
}

/** 语音购票：/api/voice */
export const voiceApi = {
  recognize: (formData) => http.post('/voice/recognize', formData),
  interpret: (payload) => http.post('/voice/interpret', payload)
}
