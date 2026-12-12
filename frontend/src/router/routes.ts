import type { RouteRecordRaw } from 'vue-router'

const HomeView = () => import('../views/HomeView.vue')
const LoginView = () => import('../views/LoginView.vue')
const VideoDetailView = () => import('../views/VideoDetailView.vue')
const UploadVideoView = () => import('../views/UploadVideoView.vue')
const AdminReviewView = () => import('../views/AdminReviewView.vue')
const ProfileView = () => import('../views/ProfileView.vue')
const AdminCommentView = () => import('../views/AdminCommentView.vue')
const NotificationView = () => import('../views/NotificationView.vue')
const AdminRecycleBinView = () => import('../views/AdminRecycleBinView.vue')
const AdminDeadLetterView = () => import('../views/AdminDeadLetterView.vue')
const AdminUserView = () => import('../views/AdminUserView.vue')

/**
 * 路由表单独成文件，方便测试直接读取 meta 权限标记，
 * 不必把整个应用（Element Plus、各页面）都加载起来。
 *
 * meta.requiresAuth  —— 需要登录
 * meta.requiresAdmin —— 需要 ADMIN 角色（同时隐含需要登录）
 */
export const routes: RouteRecordRaw[] = [
  {
    path: '/',
    component: HomeView,
    meta: { title: '首页' }
  },
  {
    path: '/login',
    component: LoginView,
    meta: { title: '登录与注册' }
  },
  {
    path: '/video/:id',
    component: VideoDetailView,
    meta: { title: '视频播放' }
  },
  {
    path: '/upload',
    component: UploadVideoView,
    meta: { title: '发布视频', requiresAuth: true }
  },
  {
    path: '/admin/review',
    component: AdminReviewView,
    meta: { title: '投稿审核', requiresAuth: true, requiresAdmin: true }
  },
  {
    path: '/profile',
    component: ProfileView,
    meta: { title: '个人中心', requiresAuth: true }
  },
  {
    path: '/admin/comments',
    component: AdminCommentView,
    meta: { title: '评论管理', requiresAuth: true, requiresAdmin: true }
  },
  {
    path: '/notifications',
    component: NotificationView,
    meta: { title: '消息中心', requiresAuth: true }
  },
  {
    path: '/admin/recycle-bin',
    component: AdminRecycleBinView,
    meta: { title: '视频回收站', requiresAuth: true, requiresAdmin: true }
  },
  {
    path: '/admin/dead-letters',
    component: AdminDeadLetterView,
    meta: { title: '死信处理', requiresAuth: true, requiresAdmin: true }
  },
  {
    path: '/admin/users',
    component: AdminUserView,
    meta: { title: '用户管理', requiresAuth: true, requiresAdmin: true }
  }
]
