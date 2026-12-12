import { ElMessage } from 'element-plus'
import type { Router } from 'vue-router'
import { isAdmin, isAuthenticated } from './auth'

/**
 * 页面级登录校验。
 *
 * 统一走 auth.ts 里的会话判断，避免页面各写一份
 * `localStorage.getItem('token')`（该键在“内存 token + refresh Cookie”方案下永远不存在，
 * 会导致已登录用户被弹回登录页）。
 */
export function requireLogin(router: Router, message = '请先登录'): boolean {
  if (isAuthenticated()) return true

  ElMessage.warning(message)
  router.replace({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
  return false
}

/** 页面级管理员校验：未登录去登录页，已登录但非管理员回首页。 */
export function requireAdmin(router: Router, message = '没有管理员权限'): boolean {
  if (!isAuthenticated()) {
    return requireLogin(router)
  }

  if (isAdmin()) return true

  ElMessage.error(message)
  router.replace('/')
  return false
}
