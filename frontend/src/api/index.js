import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'

const http = axios.create({ baseURL: '/api', timeout: 60000 })

http.interceptors.request.use(config => {
  const token = localStorage.getItem('sv_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

http.interceptors.response.use(
  res => {
    const data = res.data
    if (data && data.code !== undefined && data.code !== 0) {
      ElMessage.error(data.message || '请求失败')
      return Promise.reject(new Error(data.message))
    }
    return data
  },
  err => {
    if (err.response && err.response.status === 401) {
      localStorage.removeItem('sv_token')
      router.push('/login')
      ElMessage.error('登录已过期，请重新登录')
    } else {
      ElMessage.error(err.response?.data?.message || '网络错误')
    }
    return Promise.reject(err)
  }
)

export default http

export const authApi = {
  login: data => http.post('/auth/login', data),
  register: data => http.post('/auth/register', data),
  teeStatus: () => http.get('/auth/tee-status')
}

export const fileApi = {
  list: () => http.get('/file/list'),
  stats: () => http.get('/file/stats'),
  config: () => http.get('/file/config'),
  upload: (formData, onProgress) => http.post('/file/upload', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 660000,
    onUploadProgress: onProgress
  }),
  downloadUrl: id => `/api/file/download/${id}`,
  remove: id => http.delete(`/file/${id}`)
}

export const auditApi = {
  recent: () => http.get('/audit/recent')
}

export const adminApi = {
  users: () => http.get('/admin/users'),
  updateQuota: (id, quotaBytes) => http.put(`/admin/users/${id}/quota`, { quotaBytes })
}
