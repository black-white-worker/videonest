import { beforeEach, describe, expect, it } from 'vitest'
import {
  clearSession,
  getAccessToken,
  getStoredUser,
  hasValidSession,
  isAdmin,
  isAuthenticated,
  saveSession,
  setAccessToken
} from '../src/utils/auth'
import { adminUser, makeToken, normalUser } from './helpers/session'

describe('utils/auth 会话状态', () => {
  beforeEach(() => {
    localStorage.clear()
    clearSession()
  })

  it('未登录时所有登录态判断都为 false', () => {
    expect(hasValidSession()).toBe(false)
    expect(isAuthenticated()).toBe(false)
    expect(isAdmin()).toBe(false)
    expect(getAccessToken()).toBeNull()
    expect(getStoredUser()).toBeNull()
  })

  it('登录成功后 access token 只在内存里，localStorage 不出现 token 键', () => {
    const token = makeToken()
    saveSession(token, adminUser)

    expect(getAccessToken()).toBe(token)
    expect(isAuthenticated()).toBe(true)
    expect(getStoredUser()).toEqual(adminUser)
    // 回归保护：历史实现曾在页面里判 localStorage.getItem('token')，
    // 该键必须永远为空，登录态只能通过 isAuthenticated()/hasValidSession() 判断。
    expect(localStorage.getItem('token')).toBeNull()
  })

  it('管理员账号 isAdmin 为 true，普通用户为 false', () => {
    saveSession(makeToken(), adminUser)
    expect(isAdmin()).toBe(true)

    saveSession(makeToken(), normalUser)
    expect(isAdmin()).toBe(false)
    expect(isAuthenticated()).toBe(true)
  })

  it('内存 token 过期后 getAccessToken 返回 null，但仍可通过登录提示走续期', () => {
    saveSession(makeToken(-60), adminUser)

    expect(getAccessToken()).toBeNull()
    expect(hasValidSession()).toBe(true)
    expect(isAuthenticated()).toBe(true)
    expect(isAdmin()).toBe(true)
  })

  it('clearSession 会清空内存 token、用户信息与登录提示', () => {
    saveSession(makeToken(), adminUser)
    clearSession()

    expect(getAccessToken()).toBeNull()
    expect(getStoredUser()).toBeNull()
    expect(isAuthenticated()).toBe(false)
    expect(isAdmin()).toBe(false)
  })

  it('setAccessToken(null) 后没有登录提示时视为访客', () => {
    saveSession(makeToken(), adminUser)
    setAccessToken(null)
    localStorage.removeItem('sessionHint')

    expect(isAuthenticated()).toBe(false)
  })

  it('只有残留 userInfo 但没有登录态时不算管理员', () => {
    localStorage.setItem('userInfo', JSON.stringify(adminUser))

    expect(isAdmin()).toBe(false)
    expect(isAuthenticated()).toBe(false)
  })
})
