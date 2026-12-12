import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { NavigationGuard, RouteLocationNormalized, RouteRecordRaw } from 'vue-router'
import { createMemoryHistory, createRouter } from 'vue-router'
import { ADMIN_DENIED_MESSAGE, createAuthGuard } from '../src/router/guard'
import { routes } from '../src/router/routes'
import {
  clearSession,
  isAdmin as isAdminSession,
  isAuthenticated as isAuthenticatedSession,
  saveSession
} from '../src/utils/auth'
import { adminUser, makeToken, normalUser } from './helpers/session'

/** 只保留 path 和 meta，组件换成空壳，避免测试里加载真实页面。 */
const stubRoutes = routes.map<RouteRecordRaw>((route) => ({
  path: route.path,
  meta: route.meta,
  component: { template: '<div />' }
}))

/** 与 main.ts 一致：守卫使用真实会话判断函数，只替换了提示通道。 */
function createAppRouter(notifyDenied = vi.fn()) {
  const router = createRouter({ history: createMemoryHistory(), routes: stubRoutes })
  const guard: NavigationGuard = createAuthGuard({
    isAuthenticated: isAuthenticatedSession,
    isAdmin: isAdminSession,
    notifyDenied
  })
  router.beforeEach(guard)
  return { router, notifyDenied }
}

const fakeRoute = (overrides: Partial<RouteLocationNormalized> = {}) =>
  ({
    path: '/notifications',
    fullPath: '/notifications',
    meta: {},
    query: {},
    params: {},
    hash: '',
    name: undefined,
    matched: [],
    redirectedFrom: undefined,
    ...overrides
  }) as unknown as RouteLocationNormalized

describe('router/guard 守卫行为', () => {
  it('公开页面不做任何拦截', () => {
    const guard = createAuthGuard()

    expect(guard(fakeRoute({ fullPath: '/' }), fakeRoute(), () => {})).toBe(true)
  })

  it('未登录访问受保护页面：跳登录页并记录回跳地址', () => {
    const guard = createAuthGuard({ isAuthenticated: () => false, isAdmin: () => false })

    expect(
      guard(
        fakeRoute({ meta: { requiresAuth: true }, fullPath: '/notifications' }),
        fakeRoute(),
        () => {}
      )
    ).toEqual({ path: '/login', query: { redirect: '/notifications' } })
  })

  it('普通用户访问管理员页面：回首页并提示', () => {
    const notifyDenied = vi.fn()
    const guard = createAuthGuard({
      isAuthenticated: () => true,
      isAdmin: () => false,
      notifyDenied
    })

    expect(
      guard(
        fakeRoute({ meta: { requiresAuth: true, requiresAdmin: true }, fullPath: '/admin/review' }),
        fakeRoute(),
        () => {}
      )
    ).toEqual({ path: '/' })
    expect(notifyDenied).toHaveBeenCalledWith(ADMIN_DENIED_MESSAGE)
  })

  it('管理员访问管理员页面：放行', () => {
    const guard = createAuthGuard({ isAuthenticated: () => true, isAdmin: () => true })

    expect(
      guard(
        fakeRoute({ meta: { requiresAuth: true, requiresAdmin: true }, fullPath: '/admin/review' }),
        fakeRoute(),
        () => {}
      )
    ).toBe(true)
  })
})

describe('路由表权限标记', () => {
  it('所有 /admin/* 页面都同时要求登录与管理员角色', () => {
    const adminRoutes = routes.filter((route) => route.path.startsWith('/admin'))

    expect(adminRoutes.length).toBeGreaterThan(0)
    for (const route of adminRoutes) {
      expect(route.meta?.requiresAuth, `${route.path} 缺少 requiresAuth`).toBe(true)
      expect(route.meta?.requiresAdmin, `${route.path} 缺少 requiresAdmin`).toBe(true)
    }
  })

  it('消息中心 / 投稿 / 个人中心只要求登录，不要求管理员', () => {
    for (const path of ['/notifications', '/upload', '/profile']) {
      const route = routes.find((item) => item.path === path)

      expect(route?.meta?.requiresAuth, `${path} 缺少 requiresAuth`).toBe(true)
      expect(route?.meta?.requiresAdmin, `${path} 不应要求管理员`).toBeFalsy()
    }
  })
})

describe('登录后点击消息通知 / 管理后台（回归用例）', () => {
  beforeEach(() => {
    localStorage.clear()
    clearSession()
  })

  it('管理员登录后点消息通知不再被弹回登录页', async () => {
    saveSession(makeToken(), adminUser)
    const { router } = createAppRouter()

    await router.push('/notifications')

    expect(router.currentRoute.value.path).toBe('/notifications')
  })

  it('管理员登录后点管理后台可以进入', async () => {
    saveSession(makeToken(), adminUser)
    const { router } = createAppRouter()

    await router.push('/admin/review')

    expect(router.currentRoute.value.path).toBe('/admin/review')
  })

  it('管理员刷新页面（内存 token 丢失，只剩续期 Cookie 提示）后仍能进入管理后台', async () => {
    saveSession(makeToken(), adminUser)
    localStorage.setItem('sessionHint', '1')
    const { router } = createAppRouter()

    await router.push('/admin/users')

    expect(router.currentRoute.value.path).toBe('/admin/users')
  })

  it('普通用户直接访问管理后台会被送回首页', async () => {
    saveSession(makeToken(), normalUser)
    const { router, notifyDenied } = createAppRouter()

    await router.push('/admin/comments')

    expect(router.currentRoute.value.path).toBe('/')
    expect(notifyDenied).toHaveBeenCalledWith(ADMIN_DENIED_MESSAGE)
  })

  it('未登录访问消息通知仍然跳登录页，并带回跳参数', async () => {
    const { router } = createAppRouter()

    await router.push('/notifications')

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.currentRoute.value.query.redirect).toBe('/notifications')
  })

  it('登录页本身不受守卫影响', async () => {
    const { router } = createAppRouter()

    await router.push('/login')

    expect(router.currentRoute.value.path).toBe('/login')
  })
})
