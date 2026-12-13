import axios from 'axios'
import { ElMessage } from 'element-plus'
import { auth, clearAuth } from '../store/auth'

// 统一出口：后端固定返回 { code, message, data }，code !== 0 一律当错误提示。
// silent: true 的请求不弹全局 toast（图片缺失、条款未收录这类“预期内为空”的场景）
const http = axios.create({
  baseURL: '/api',
  timeout: 60000
})

function toLogin() {
  if (window.location.pathname === '/login') return
  clearAuth()
  window.location.replace('/login')
}

http.interceptors.request.use((config) => {
  if (auth.token) {
    config.headers.Authorization = `Bearer ${auth.token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    const silent = (response.config as any).silent === true
    if (body && typeof body.code === 'number' && body.code !== 0) {
      if (body.code === 401) {
        toLogin()
        return Promise.reject(new Error(body.message || '登录已失效'))
      }
      if (!silent) {
        ElMessage.error(body.message || '请求失败')
      }
      return Promise.reject(new Error(body.message))
    }
    return body ? body.data : body
  },
  (error) => {
    const silent = (error?.config as any)?.silent === true
    if (error?.response?.status === 401) {
      toLogin()
      return Promise.reject(error)
    }
    const msg = error?.response?.data?.message || error.message || '网络异常'
    if (!silent) {
      ElMessage.error(msg)
    }
    return Promise.reject(error)
  }
)

export default http
