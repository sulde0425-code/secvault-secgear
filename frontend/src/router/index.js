import { createRouter, createWebHistory } from 'vue-router'
import Login from '../views/Login.vue'
import FileManager from '../views/FileManager.vue'
import Admin from '../views/Admin.vue'

const routes = [
  { path: '/', redirect: '/files' },
  { path: '/login', name: 'login', component: Login },
  { path: '/files', name: 'files', component: FileManager, meta: { requiresAuth: true } },
  { path: '/admin', name: 'admin', component: Admin, meta: { requiresAuth: true, requiresAdmin: true } }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('sv_token')
  if (to.meta.requiresAuth && !token) {
    next('/login')
  } else if (to.meta.requiresAdmin && localStorage.getItem('sv_role') !== 'ADMIN') {
    next('/files')  // 普通用户强制回到文件页，后端仍有 403 兜底
  } else if (to.path === '/login' && token) {
    next('/files')
  } else {
    next()
  }
})

export default router
