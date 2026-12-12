import { describe, expect, it } from 'vitest'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'

const SRC_DIR = join(process.cwd(), 'src')
const TOKEN_STORAGE = /localStorage\.(getItem|setItem|removeItem)\(\s*['"]token['"]/

function listSourceFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name)
    if (statSync(full).isDirectory()) return listSourceFiles(full)
    return /\.(ts|vue)$/.test(name) ? [full] : []
  })
}

/** 注释里写 `localStorage.getItem('token')` 是允许的（用于说明历史坑），只检查真实代码行。 */
function isComment(line: string): boolean {
  const trimmed = line.trimStart()

  return trimmed.startsWith('//') || trimmed.startsWith('*') || trimmed.startsWith('/*')
}

describe('登录态读取方式（防止同类问题回退）', () => {
  it('src 里没有任何代码把 localStorage 的 token 当作登录凭证', () => {
    const violations = listSourceFiles(SRC_DIR).flatMap((file) =>
      readFileSync(file, 'utf8')
        .split(/\r?\n/)
        .map((line, index) => ({ line, index }))
        .filter(({ line }) => !isComment(line) && TOKEN_STORAGE.test(line))
        .map(({ line, index }) => `${relative(SRC_DIR, file)}:${index + 1} ${line.trim()}`)
    )

    expect(
      violations,
      'access token 只存在内存里，localStorage 没有 token 键；请改用 utils/auth 的 isAuthenticated() / isAdmin()'
    ).toEqual([])
  })

  it('受保护页面不会自己写死跳转 /login 的登录判断（应走 session-guard）', () => {
    const pages = [
      'views/NotificationView.vue',
      'views/UploadVideoView.vue',
      'views/ProfileView.vue'
    ]
    const hardCoded = pages.filter((page) => {
      const source = readFileSync(join(SRC_DIR, page), 'utf8')
      return /if\s*\(\s*localStorage/.test(source)
    })

    expect(hardCoded).toEqual([])
  })
})
