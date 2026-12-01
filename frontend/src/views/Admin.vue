<template>
  <el-container class="layout">
    <el-header class="header">
      <div class="logo">
        <span class="logo-mark">SV</span>
        <span class="logo-text">SecVault <small>管理后台</small></span>
      </div>
      <div class="header-right">
        <span class="username">{{ username }}</span>
        <el-button size="small" @click="router.push('/files')">返回文件</el-button>
        <el-button size="small" @click="logout">退出登录</el-button>
      </div>
    </el-header>

    <el-main class="main">
      <div class="page-title">
        <div>
          <h2>用户与配额管理</h2>
          <p>查看每位用户的用量，调整可存空间上限</p>
        </div>
        <el-button size="small" @click="load">刷新</el-button>
      </div>

      <el-card shadow="never">
        <el-table :data="users" v-loading="loading" stripe>
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="username" label="用户名" min-width="140" />
          <el-table-column label="角色" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="row.role === 'ADMIN' ? 'danger' : 'info'">{{ row.role }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="fileCount" label="文件数" width="90" />
          <el-table-column label="已用" width="120">
            <template #default="{ row }">{{ formatSize(row.usedBytes) }}</template>
          </el-table-column>
          <el-table-column label="配额" width="120">
            <template #default="{ row }">{{ formatSize(row.quotaBytes) }}</template>
          </el-table-column>
          <el-table-column label="使用率" min-width="180">
            <template #default="{ row }">
              <el-progress :percentage="percent(row)" :status="percent(row) >= 90 ? 'exception' : ''" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openEdit(row)">调整配额</el-button>
            </template>
          </el-table-column>
          <template #empty><div class="empty">暂无用户</div></template>
        </el-table>
      </el-card>
    </el-main>

    <el-dialog v-model="dialogVisible" title="调整存储配额" width="440px">
      <p class="dialog-tip">用户：<b>{{ editing?.username }}</b>　当前已用 {{ formatSize(editing?.usedBytes || 0) }}</p>
      <el-form label-width="100px">
        <el-form-item label="配额（MB）">
          <el-input-number v-model="quotaMB" :min="1" :max="10240" step="10" />
        </el-form-item>
      </el-form>
      <p class="dialog-tip">保存后该用户可存空间变为 {{ formatSize(quotaMB * 1024 * 1024) }}</p>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { adminApi } from '../api'

const router = useRouter()
const username = localStorage.getItem('sv_username') || '管理员'
const users = ref([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editing = ref(null)
const quotaMB = ref(100)

async function load() {
  loading.value = true
  try {
    const res = await adminApi.users()
    users.value = res.data || []
  } finally {
    loading.value = false
  }
}

function percent(row) {
  const q = row.quotaBytes || 0
  return q > 0 ? Math.min(100, Math.round((row.usedBytes || 0) * 100 / q)) : 0
}

function openEdit(row) {
  editing.value = row
  quotaMB.value = Math.max(1, Math.round((row.quotaBytes || 104857600) / 1024 / 1024))
  dialogVisible.value = true
}

async function save() {
  saving.value = true
  try {
    await adminApi.updateQuota(editing.value.id, Math.round(quotaMB.value * 1024 * 1024))
    ElMessage.success('配额已更新')
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

function logout() {
  localStorage.removeItem('sv_token')
  localStorage.removeItem('sv_username')
  localStorage.removeItem('sv_role')
  router.push('/login')
}

function formatSize(n) {
  if (!n) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  let i = 0, v = n
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++ }
  return v.toFixed(i === 0 ? 0 : 1) + ' ' + units[i]
}

onMounted(load)
</script>

<style scoped>
.layout { min-height: 100%; }
.header { display: flex; align-items: center; justify-content: space-between; background: #fff; border-bottom: 1px solid #e8eaed; height: 64px; }
.logo { display: flex; align-items: center; gap: 10px; }
.logo-mark { width: 34px; height: 34px; border-radius: 9px; background: #1f6feb; color: #fff; font-weight: 700; line-height: 34px; text-align: center; }
.logo-text { font-size: 17px; font-weight: 600; color: #1a1a1a; }
.logo-text small { font-size: 12px; font-weight: 400; color: #999; margin-left: 8px; }
.header-right { display: flex; align-items: center; gap: 14px; }
.username { color: #555; font-size: 14px; }
.main { max-width: 1200px; margin: 0 auto; padding: 28px 24px; width: 100%; }
.page-title { display: flex; justify-content: space-between; align-items: center; margin-bottom: 22px; }
.page-title h2 { margin: 0 0 6px; font-size: 22px; }
.page-title p { margin: 0; color: #888; font-size: 13px; }
.dialog-tip { color: #777; font-size: 13px; line-height: 1.6; }
.empty { padding: 30px; color: #999; }
</style>
