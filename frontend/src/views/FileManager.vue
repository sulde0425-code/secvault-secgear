<template>
  <el-container class="layout">
    <el-header class="header">
      <div class="logo">
        <span class="logo-mark">SV</span>
        <span class="logo-text">SecVault <small>机密文件存储系统</small></span>
      </div>
      <div class="header-right">
        <el-tag  :type="teeTagType" size="small" effect="dark">
          {{ teeBadge }}
        </el-tag>
        <span class="username">{{ username }}</span>
        <el-button v-if="isAdmin" size="small" type="primary" plain @click="goAdmin">管理后台</el-button>
        <el-button size="small" @click="logout">退出登录</el-button>
      </div>
    </el-header>

    <el-main class="main">
      <div class="page-title">
        <div>
          <h2>我的加密文件</h2>
          <p>集中管理文件、存储配额与加密方式</p>
        </div>
        <el-button type="primary" :icon="UploadFilled" @click="uploadOpen = true">上传文件</el-button>
      </div>

      <el-dialog v-model="uploadOpen" title="上传文件" width="min(520px, 92vw)"
        :close-on-click-modal="false" :close-on-press-escape="!uploading" :show-close="!uploading">
        <el-upload drag :auto-upload="false" :show-file-list="false" :disabled="uploading" :on-change="selectFile">
          <el-icon :size="30"><UploadFilled /></el-icon>
          <div>拖放文件到这里，或点击选择</div>
          <small>单文件上限 {{ uploadLimitLabel }} · 剩余 {{ formatSize(stats.remaining) }}</small>
        </el-upload>
        <div v-if="selected" class="selection">
          <strong>{{ selected.name }}</strong>
          <span>{{ formatSize(selected.size) }}</span>
          <label for="display-name">显示名称</label>
          <el-input id="display-name" v-model="displayName" :disabled="uploading" placeholder="留空时使用原文件名" />
          <el-checkbox v-model="compress" :disabled="uploading">加密前压缩</el-checkbox>
          <small v-if="compress && COMPRESSED_EXT.test(selected.name)">此格式通常已压缩，再压缩节省的空间有限。</small>
        </div>
        <p v-if="uploadError" role="alert" class="upload-error">{{ uploadError }}</p>
        <div v-if="uploading" role="status">
          <p>{{ progress === 100 ? '服务端正在处理文件…' : '正在传输文件…' }}</p>
          <el-progress :percentage="progress" :indeterminate="progress === 100" />
        </div>
        <template #footer>
          <el-button :disabled="uploading" @click="uploadOpen = false">关闭</el-button>
          <el-button type="primary" :disabled="!selected || !uploadLimit" :loading="uploading" @click="handleUpload">
            {{ uploadError && selected ? '重试上传' : '确认上传' }}
          </el-button>
        </template>
      </el-dialog>

      <el-row :gutter="16" class="stat-row">
        <el-col :xs="24" :sm="8"><el-card><div class="stat"><span>文件总数</span><b>{{ stats.count }}</b></div></el-card></el-col>
        <el-col :xs="24" :sm="8"><el-card><div class="stat">
          <span>已用空间 / 配额</span>
          <b>{{ formatSize(stats.totalSize) }} / {{ formatSize(stats.quota) }}</b>
          <el-progress :percentage="usagePercent" :status="usagePercent >= 90 ? 'exception' : (usagePercent >= 70 ? 'warning' : '')" :stroke-width="8" />
          <span class="quota-hint">剩余 {{ formatSize(stats.remaining) }}</span>
        </div></el-card></el-col>
        <el-col :xs="24" :sm="8"><el-card><div class="stat"><span>运行模式</span><b class="ok">{{ teeModeLabel }}</b><span>{{ teeHint }}</span></div></el-card></el-col>
      </el-row>

      <el-card v-if="isAdmin" class="tee-card" shadow="never">
        <template #header>
          <div class="tee-card-title">
            <span class="tee-dot" :class="teeMode"></span>
            <b>机密计算引擎</b>
            <el-tag size="small" :type="teeTagType">{{ teeModeLabel }}</el-tag>
          </div>
        </template>
        <div class="tee-body">
          <div class="tee-metric">
            <span class="k">运行状态</span><span class="v">{{ teeInfo.description || '加载中…' }}</span>
          </div>
          <div class="tee-metric">
            <span class="k">加密算法</span><span class="v">{{ teeInfo.algorithm || '—' }}</span>
          </div>
          <div class="tee-metric">
            <span class="k">密钥保护</span><span class="v">{{ isTee ? 'cc_enclave_seal_data（TEE 内密封）' : 'Java 进程生成（演示）' }}</span>
          </div>
          <div class="tee-metric">
            <span class="k">可信接口</span><span class="v">EDL: gen_sealed_key / encrypt_buffer / decrypt_buffer</span>
          </div>
        </div>
        <div class="tee-note">{{ teeHint }}</div>
      </el-card>

      <el-card class="table-card">
        <template #header>
          <div class="table-heading">
            <strong>文件列表</strong>
            <el-input v-model="query" clearable aria-label="搜索文件名" placeholder="搜索文件名" />
          </div>
        </template>
        <el-table :data="visibleFiles" v-loading="loading" stripe>
          <el-table-column type="index" label="#" width="60" />
          <el-table-column label="文件名" min-width="240">
            <template #default="{ row }">
              <span class="file-name">{{ row.displayName || row.originalName }}</span>
              <span v-if="row.displayName && row.displayName !== row.originalName" class="origin-name">原名：{{ row.originalName }}</span>
              <el-tag v-if="row.compressed === 1" size="small" type="info" class="zip-tag">已压缩</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="size" label="大小" width="120">
            <template #default="{ row }">{{ formatSize(row.size) }}</template>
          </el-table-column>
          <el-table-column prop="algorithm" label="加密算法" width="240" />
          <el-table-column prop="uploadTime" label="上传时间" width="180" />
          <el-table-column label="操作" width="180" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" :loading="downloading.has(row.id)" @click="download(row)">下载</el-button>
              <el-button link type="danger" @click="remove(row)">删除</el-button>
            </template>
          </el-table-column>
          <template #empty><div class="empty">{{ query ? '没有匹配的文件' : '暂无文件，点击上传文件开始' }}</div></template>
        </el-table>
      </el-card>

      <el-card v-if="isAdmin" class="log-card" header="最近操作审计">
        <el-table :data="logs" size="small">
          <el-table-column prop="createdAt" label="时间" width="190" />
          <el-table-column prop="username" label="用户" width="120" />
          <el-table-column prop="operation" label="操作" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="tagType(row.operation)">{{ row.operation }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="detail" label="详情" min-width="240" />
        </el-table>
      </el-card>
    </el-main>
  </el-container>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'
import { fileApi, auditApi, authApi } from '../api'

const router = useRouter()
const username = localStorage.getItem('sv_username') || '用户'
const files = ref([])
const logs = ref([])
const stats = ref({ count: 0, totalSize: 0, quota: 104857600, remaining: 104857600 })
const teeInfo = ref({ enabled: false, mode: '', algorithm: '', description: '' })
const loading = ref(false)
const uploading = ref(false)
const uploadOpen = ref(false)
const selected = ref(null)
const uploadError = ref('')
const progress = ref(0)
const downloading = ref(new Set())
const query = ref('')
const visibleFiles = computed(() => files.value.filter(file =>
  [file.displayName, file.originalName].some(name =>
    name?.toLowerCase().includes(query.value.trim().toLowerCase()))
))
// 角色由登录接口下发，前端仅做展示控制，真正的权限在后端 @RequireAdmin 拦截
const isAdmin = computed(() => localStorage.getItem('sv_role') === 'ADMIN')
const usagePercent = computed(() => {
  const q = stats.value.quota || 0
  return q > 0 ? Math.min(100, Math.round((stats.value.totalSize || 0) * 100 / q)) : 0
})
// 上传上限由服务端 /api/file/config 下发，不再前端硬编码
const uploadLimit = ref(null)
const uploadLimitLabel = ref('正在读取')
const displayName = ref('')
const compress = ref(false)
// 这些格式本身就已压缩，再压几乎无收益（只是提示，不阻止用户选择）
const COMPRESSED_EXT = /\.(jpg|jpeg|png|gif|bmp|webp|mp4|avi|mov|mkv|mp3|aac|flac|zip|rar|7z|gz|bz2|xz|pdf)$/i

const teeMode = computed(() => teeInfo.value.mode)
const isTee = computed(() => !!teeInfo.value.enabled)
const teeModeLabel = computed(() => ({
  sgx: 'SGX 模拟',
  prod: '硬件 TEE 配置',
  'mysql-demo': '演示加密',
  demo: '演示加密'
}[teeMode.value] || '状态未知'))
const teeBadge = teeModeLabel
const teeTagType = computed(() => teeMode.value === 'prod' ? 'info' : 'warning')
const teeHint = computed(() => ({
  sgx: '模拟环境，无硬件隔离。',
  prod: '此页面尚未验证硬件证明。',
  demo: '文件由 Java 进程加密。',
  'mysql-demo': '文件由 Java 进程加密。'
}[teeMode.value] || '暂未获取运行模式。'))

async function loadTeeStatus() {
  if (!isAdmin.value) return  // 普通用户不请求管理员专属接口
  try {
    const res = await authApi.teeStatus()
    teeInfo.value = res.data || teeInfo.value
  } catch (e) {
    // 状态接口不可用时保持默认展示
  }
}

async function loadConfig() {
  try {
    const res = await fileApi.config()
    if (res.data) {
      teeInfo.value = { ...teeInfo.value, mode: res.data.teeMode || teeInfo.value.mode }
      uploadLimit.value = res.data.maxUploadBytes || uploadLimit.value
      uploadLimitLabel.value = res.data.maxUploadLabel || uploadLimitLabel.value
    }
  } catch (e) {
    // 等待有效的服务端上传上限
  }
}

async function load() {
  loading.value = true
  try {
    const [f, s] = await Promise.all([fileApi.list(), fileApi.stats()])
    files.value = f.data || []
    stats.value = s.data || { count: 0, totalSize: 0, quota: 104857600, remaining: 104857600 }
    if (isAdmin.value) {
      try {
        const l = await auditApi.recent()
        logs.value = l.data || []
      } catch (e) {
        logs.value = []
      }
    }
  } finally {
    loading.value = false
  }
}
onMounted(() => { loadConfig(); loadTeeStatus(); load().catch(() => {}) })

function selectFile({ raw }) {
  selected.value = raw
  displayName.value = ''
  uploadError.value = ''
  compress.value = false
}

async function handleUpload() {
  const file = selected.value
  if (!file || !uploadLimit.value || uploading.value) return
  if (!file.size || file.size > uploadLimit.value || file.size > stats.value.remaining) {
    uploadError.value = !file.size ? '请选择非空文件。' : file.size > uploadLimit.value
      ? `文件超过单文件上限（${uploadLimitLabel.value}），请选择较小的文件。`
      : '剩余空间不足，请释放空间后重试。'
    return
  }
  uploading.value = true
  progress.value = 0
  uploadError.value = ''
  const form = new FormData()
  form.append('file', file)
  if (displayName.value.trim()) form.append('displayName', displayName.value.trim())
  form.append('compress', String(compress.value))
  try {
    await fileApi.upload(form, event => {
      if (event.total) progress.value = Math.floor(event.loaded * 100 / event.total)
    })
    ElMessage.success('文件已加密存储')
    selected.value = null
    uploadOpen.value = false
    load().catch(() => {})
  } catch (error) {
    uploadError.value = error.response?.data?.message ||
      (error.response || !error.isAxiosError ? error.message : '连接中断，请查看文件列表后再重试。')
  } finally {
    uploading.value = false
  }
}

async function download(row) {
  if (downloading.value.has(row.id)) return
  downloading.value.add(row.id)
  try {
    const token = localStorage.getItem('sv_token')
    const response = await fetch(fileApi.downloadUrl(row.id), {
      headers: { Authorization: `Bearer ${token}` }
    })
    if (!response.ok || response.headers.get('content-type')?.includes('application/json') &&
      !response.headers.get('content-disposition')) {
      const error = await response.json().catch(() => null)
      throw new Error(error?.message || (response.status === 401 ? '登录已过期，请重新登录。' : '下载失败，请重试。'))
    }
    const url = URL.createObjectURL(await response.blob())
    const link = document.createElement('a')
    link.href = url
    link.download = row.displayName || row.originalName
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (error) {
    ElMessage.error(error.message || '下载失败，请重试。')
  } finally {
    downloading.value.delete(row.id)
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除「${row.displayName || row.originalName}」吗？此操作无法撤销。`, '提示', { type: 'warning' })
    await fileApi.remove(row.id)
    ElMessage.success('删除成功')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e?.message !== 'cancel') { /* ignore */ }
  }
}

function goAdmin() {
  router.push('/admin')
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
function tagType(op) {
  return { UPLOAD: 'primary', DOWNLOAD: 'success', DELETE: 'danger', LOGIN: 'info' }[op] || 'info'
}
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
.page-title { display: flex; justify-content: space-between; align-items: center; margin-bottom: 22px; gap: 20px; }
.page-title h2 { margin: 0 0 6px; font-size: 22px; }
.page-title p { margin: 0; color: #888; font-size: 13px; }
.stat-row { margin-bottom: 18px; }
.stat { display: flex; flex-direction: column; gap: 8px; }
.stat span { color: #888; font-size: 13px; }
.stat b { font-size: 26px; color: #1a1a1a; }
.stat b.ok { color: #16a34a; font-size: 19px; line-height: 34px; }
.stat .el-progress { margin-top: 2px; }
.quota-hint { color: #909399; font-size: 12px; }
.tee-card { margin-bottom: 18px; border-color: #e3e8ef; }
.tee-card-title { display: flex; align-items: center; gap: 10px; font-size: 15px; }
.tee-dot { width: 10px; height: 10px; border-radius: 50%; display: inline-block; background: #eab308; }
.tee-dot.sgx, .tee-dot.prod { background: #16a34a; box-shadow: 0 0 0 3px rgba(22,163,74,.15); }
.tee-body { display: grid; grid-template-columns: repeat(2, 1fr); gap: 14px 32px; }
.tee-metric { display: flex; flex-direction: column; gap: 4px; }
.tee-metric .k { color: #909399; font-size: 12px; }
.tee-metric .v { color: #303133; font-size: 14px; font-weight: 500; }
.tee-note { margin-top: 16px; padding: 10px 14px; background: #f4f8ff; border-left: 3px solid #1f6feb; color: #5a6b82; font-size: 12px; line-height: 1.7; }
.file-name { font-weight: 500; }
.origin-name { display: block; color: #999; font-size: 12px; margin-top: 2px; }
.zip-tag { margin-left: 8px; }
.table-card { margin-bottom: 18px; }
.log-card { margin-bottom: 20px; }
.empty { padding: 30px; color: #999; }

.layout {
  min-height: 100vh;
  color: #e5efff;
  background: radial-gradient(ellipse at top right, #153650, transparent 48%), #091322;
}
.header { background: #0d1a2a; border-color: #233953; }
.logo-mark { background: #68e6d1; color: #09242e; }
.logo-text, .username { color: #e5efff; }
.logo-text small, .page-title p, .stat span { color: #a6b9cf; }
.page-title { padding: 26px; border: 1px solid #31516b; border-radius: 18px; background: #13283c; }
.page-title h2 { font-size: clamp(24px, 4vw, 36px); }
.stat-row :deep(.el-card) { background: #112236; border-color: #29435e; height: 100%; }
.stat b, .stat b.ok { color: #73e5d1; }
.table-card, .log-card, .tee-card {
  --el-card-bg-color: #112236;
  --el-card-border-color: #29435e;
  color: #e5efff;
}
.layout :deep(.el-table) {
  --el-table-bg-color: #112236;
  --el-table-tr-bg-color: #112236;
  --el-fill-color-lighter: #162b40;
  --el-table-header-bg-color: #162b40;
  --el-table-row-hover-bg-color: #1b354c;
  --el-table-border-color: #29435e;
  --el-table-text-color: #dce9fa;
  --el-table-header-text-color: #b7cbe0;
}
.tee-metric .v { color: #e5efff; }
.tee-note { background: #162b40; color: #b7cbe0; }
.table-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.table-heading .el-input { width: min(240px, 60%); }
.selection { display: grid; gap: 8px; margin-top: 16px; overflow-wrap: anywhere; }
.upload-error { color: #a52334; }
@media (max-width: 767px) {
  .main { padding: 16px; }
  .header { padding: 10px 16px; gap: 10px; flex-wrap: wrap; height: auto; }
  .header-right { gap: 8px; flex-wrap: wrap; }
  .logo-text small { display: none; }
  .page-title { align-items: flex-start; flex-direction: column; padding: 20px; }
  .stat-row .el-col { margin-bottom: 10px; }
  .tee-body { grid-template-columns: 1fr; }
}
</style>
