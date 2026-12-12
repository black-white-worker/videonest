import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Router } from 'vue-router'
import { ElMessage } from 'element-plus'
import { clearSession, saveSession, setAccessToken } from '../src/utils/auth'
import { requireAdmin, requireLogin } from '../src/utils/session-guard'
import { adminUser, makeToken, normalUser } from './helpers/session'

vi.mock('element-plus', () => ({
  ElMessage: {
    warning: vi.fn(),
    error: vi.fn()
  }
}))

const warningSpy = vi.mocked(ElMessage.warning)
const errorSpy = vi.mocked(ElMessage.error)

function createRouterStub(fullPath = '/notifications') {
  const replace = vi.fn()
  return {
    router: { replace, currentRoute: { value: { fullPath } } } as unknown as Router,
    replace
  }
}

describe('utils/session-guard 页面级会话校验', () => {
  beforeEach(() => {
    localStorage.clear()
    clearSession()
    warningSpy.mockClear()
    errorSpy.mockClear()
  })

  it('requireLogin：已登录（内存 token 有效）时直接放行', () => {
    saveSession(makeToken(), normalUser)
    const { router, replace } = createRouterStub()

    expect(requireLogin(router)).toBe(true)
    expect(replace).not.toHaveBeenCalled()
    expect(warningSpy).not.toHaveBeenCalled()
  })

  it('requireLogin：刷新后 token 在内存中已丢失但登录提示还在时，仍视为已登录', () => {
    saveSession(makeToken(), normalUser)
    // 模拟页面刷新：模块内存里的 access token 清空，只剩 sessionHint + userInfo
    setAccessToken(null)
    const { router } = createRouterStub()

    expect(requireLogin(router)).toBe(true)
  })

  it('requireLogin：未登录时提示并带 redirect 跳登录页', () => {
    const { router, replace } = createRouterStub('/notifications')

    expect(requireLogin(router)).toBe(false)
    expect(warningSpy).toHaveBeenCalledWith('请先登录')
    expect(replace).toHaveBeenCalledWith({
      path: '/login',
      query: { redirect: '/notifications' }
    })
  })

  it('requireAdmin：管理员放行', () => {
    saveSession(makeToken(), adminUser)
    const { router, replace } = createRouterStub('/admin/review')

    expect(requireAdmin(router)).toBe(true)
    expect(replace).not.toHaveBeenCalled()
  })

  it('requireAdmin：普通用户回首页而不是登录页', () => {
    saveSession(makeToken(), normalUser)
    const { router, replace } = createRouterStub('/admin/review')

    expect(requireAdmin(router)).toBe(false)
    expect(errorSpy).toHaveBeenCalledWith('没有管理员权限')
    expect(replace).toHaveBeenCalledWith('/')
  })

  it('requireAdmin：未登录先去登录页，登录后能回到原地址', () => {
    const { router, replace } = createRouterStub('/admin/users')

    expect(requireAdmin(router)).toBe(false)
    expect(warningSpy).toHaveBeenCalledWith('请先登录')
    expect(replace).toHaveBeenCalledWith({
      path: '/login',
      query: { redirect: '/admin/users' }
    })
  })
})
