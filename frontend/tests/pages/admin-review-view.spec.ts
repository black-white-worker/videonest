import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import ElementPlus from 'element-plus'
import { clearSession, saveSession } from '../../src/utils/auth'
import { adminUser, makeToken, normalUser } from '../helpers/session'

const getPendingVideos = vi.fn()
const reviewVideo = vi.fn()

vi.mock('../../src/api/admin', () => ({
  getPendingVideos: (...args: unknown[]) => getPendingVideos(...args),
  reviewVideo: (...args: unknown[]) => reviewVideo(...args)
}))

vi.mock('element-plus', async () => {
  const actual = await vi.importActual<typeof import('element-plus')>('element-plus')
  return {
    ...actual,
    default: actual.default,
    ElMessage: { warning: vi.fn(), error: vi.fn(), success: vi.fn() },
    ElMessageBox: { confirm: vi.fn(), prompt: vi.fn() }
  }
})

const stubRoutes = [
  { path: '/', component: { template: '<div />' } },
  { path: '/login', component: { template: '<div />' } },
  { path: '/admin/review', component: { template: '<div />' } }
]

async function mountReviewPage(router: Router): Promise<VueWrapper> {
  const AdminReviewView = (await import('../../src/views/AdminReviewView.vue')).default
  const wrapper = mount(AdminReviewView, {
    global: {
      plugins: [router, ElementPlus],
      stubs: { AdminShell: { template: '<section><slot /></section>' } }
    }
  })
  await flushPromises()
  return wrapper
}

describe('AdminReviewView 管理后台', () => {
  beforeEach(() => {
    localStorage.clear()
    clearSession()
    getPendingVideos.mockResolvedValue({ records: [], total: 0 })
  })

  it('管理员登录后进入管理后台不会被弹回登录页，并会拉取待审核列表', async () => {
    saveSession(makeToken(), adminUser)
    const router = createRouter({ history: createMemoryHistory(), routes: stubRoutes })
    await router.push('/admin/review')

    const wrapper = await mountReviewPage(router)

    expect(router.currentRoute.value.path).toBe('/admin/review')
    expect(getPendingVideos).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('普通用户访问管理后台会被送回首页，且不请求审核接口', async () => {
    saveSession(makeToken(), normalUser)
    const router = createRouter({ history: createMemoryHistory(), routes: stubRoutes })
    await router.push('/admin/review')

    const wrapper = await mountReviewPage(router)

    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/'))
    expect(getPendingVideos).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('未登录访问管理后台会被送到登录页', async () => {
    const router = createRouter({ history: createMemoryHistory(), routes: stubRoutes })
    await router.push('/login')

    const wrapper = await mountReviewPage(router)

    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/login'))
    expect(getPendingVideos).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
