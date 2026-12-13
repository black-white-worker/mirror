import { reactive } from 'vue'

const TOKEN_KEY = 'bj_token'
const USER_KEY = 'bj_user'

export interface AuthUser {
  id: number
  username: string
  displayName: string
  role: string
}

function readUser(): AuthUser | null {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

/** 单机演示的登录态：token 存 localStorage，用户信息只用于顶栏展示 */
export const auth = reactive<{ token: string; user: AuthUser | null }>({
  token: localStorage.getItem(TOKEN_KEY) || '',
  user: readUser()
})

export function setAuth(token: string, user: AuthUser) {
  auth.token = token
  auth.user = user
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(USER_KEY, JSON.stringify(user))
}

export function clearAuth() {
  auth.token = ''
  auth.user = null
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

export function isLoggedIn() {
  return !!auth.token
}
