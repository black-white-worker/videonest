import type { NavigationGuard } from 'vue-router'
import { hasValidSession, isAdmin } from '../utils/auth'

export const ADMIN_DENIED_MESSAGE = '没有管理员权限'

export interface AuthGuardDeps {
  /** 是否已登录，默认读取内存 token + 本地登录提示（见 utils/auth.ts）。 */
  isAuthenticated: () => boolean
  /** 是否为管理员，默认读取本地缓存的用户角色。 */
  isAdmin: () => boolean
  /** 权限不足时的提示通道，默认不提示（由调用方注入 ElMessage 等实现）。 */
  notifyDenied?: (message: string) => void
}

const defaultDeps: AuthGuardDeps = {
  isAuthenticated: hasValidSession,
  isAdmin
}

/**
 * 全局登录/角色守卫。
 *
 * - `meta.requiresAuth`：未登录跳登录页，并带上 redirect 以便登录后回跳；
 * - `meta.requiresAdmin`：隐含需要登录，非管理员回首页。
 *
 * 之所以把登录判断收在一处，是因为 token 只存在内存里（刷新后靠 refresh Cookie 换回），
 * 页面里若再用 `localStorage.getItem('token')` 判断就会把已登录用户弹回登录页。
 */
export function createAuthGuard(deps: AuthGuardDeps = defaultDeps): NavigationGuard {
  return (to) => {
    const needsAuth = Boolean(to.meta.requiresAuth || to.meta.requiresAdmin)
    if (!needsAuth) return true

    if (!deps.isAuthenticated()) {
      return { path: '/login', query: { redirect: to.fullPath } }
    }

    if (to.meta.requiresAdmin && !deps.isAdmin()) {
      deps.notifyDenied?.(ADMIN_DENIED_MESSAGE)
      return { path: '/' }
    }

    return true
  }
}
