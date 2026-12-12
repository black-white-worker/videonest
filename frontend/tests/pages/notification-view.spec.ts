import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import { nextTick } from 'vue'
import ElementPlus from 'element-plus'
import { clearSession, saveSession } from '../../src/utils/auth'
import { adminUser, makeToken, normalUser } from '../helpers/session'

const getNotifications = vi.fn()
const getUnreadNotificationCount = vi.fn()
const markNotificationRead = vi.fn()

vi.mock('../../src/api/notification', () => ({
  getNotifications: (...args: unknown[]) => getNotifications(...args),
  getUnreadNotificationCount: (...args: unknown[]) => getUnreadNotificationCount(...args),
  markNotificationRead: (...args: unknown[]) => markNotificationRead(...args)
}))

vi.mock('element-plus', async () => {
  const actual = await vi.importActual<typeof import('element-plus')>('element-plus')
  return {
    ...actual,
    default: actual.default,
    ElMessage: { warning: vi.fn(), error: vi.fn(), success: vi.fn() }
  }
})

const stubRoutes = [
  { path: '/', component: { template: '<div />' } },
  { path: '/login', component: { template: '<div />' } },
  { path: '/notifications', component: { template: '<div />' } }
]

function createAppRouter() {
  return createRouter({ history: createMemoryHistory(), routes: stubRoutes })
}

async function mountPage(router: Router): Promise<VueWrapper> {
  const NotificationView = (await import('../../src/views/NotificationView.vue')).default
  const wrapper = mount(NotificationView, {
    global: {
      plugins: [router, ElementPlus],
      stubs: { SiteHeader: { template: '<header><slot name="nav" /></header>' } }
    }
  })
  await nextTick()
  await nextTick()
  return wrapper
}

describe('NotificationView 消息中心', () => {
  beforeEach(() => {
    localStorage.clear()
    clearSession()
    getNotifications.mockResolvedValue({ records: [], total: 0 })
    getUnreadNotificationCount.mockResolvedValue(3)
  })

  it('已登录用户进入消息中心不会被弹回登录页，并会拉取通知', async () => {
    saveSession(makeToken(), adminUser)
    const router = createAppRouter()
    await router.push('/notifications')

    const wrapper = await mountPage(router)

    expect(router.currentRoute.value.path).toBe('/notifications')
    expect(getNotifications).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('刷新后（内存 token 丢失、只剩 sessionHint）仍然正常加载', async () => {
    saveSession(makeToken(), normalUser)
    const { setAccessToken } = await import('../../src/utils/auth')
    setAccessToken(null)
    const router = createAppRouter()
    await router.push('/notifications')

    const wrapper = await mountPage(router)

    expect(router.currentRoute.value.path).toBe('/notifications')
    expect(getNotifications).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('未登录访问仍然跳回登录页，且不请求通知接口', async () => {
    const router = createAppRouter()
    await router.push('/login')

    const wrapper = await mountPage(router)

    expect(router.currentRoute.value.path).toBe('/login')
    expect(getNotifications).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
