import type { StoredUser } from '../../src/utils/auth'

function base64Url(value: string): string {
  return btoa(value).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '')
}

/**
 * 构造一个只有 header/payload 的假 JWT，足够被 utils/auth 的 isUsableJwt 解析。
 */
export function makeToken(expiresInSeconds = 900): string {
  const header = base64Url(JSON.stringify({ alg: 'HS256', typ: 'JWT' }))
  const payload = base64Url(
    JSON.stringify({ sub: '1', exp: Math.floor(Date.now() / 1000) + expiresInSeconds })
  )
  return `${header}.${payload}.test-signature`
}

export const adminUser: StoredUser = {
  userId: 1,
  username: 'admin',
  nickname: 'admin',
  role: 'ADMIN'
}

export const normalUser: StoredUser = {
  userId: 2,
  username: 'viewer',
  nickname: '观众',
  role: 'USER'
}
