<template>
  <div class="login-page">
    <div class="login-card">
      <div class="brand">
        <div class="brand-icon">SV</div>
        <h1>SecVault 机密文件存储</h1>
        <p>基于 openEuler · SecGear 的加密存储原型</p>
      </div>

      <el-tabs v-model="mode" class="tabs">
        <el-tab-pane label="登录" name="login" />
        <el-tab-pane label="注册" name="register" />
      </el-tabs>

      <el-form :model="form" label-width="0" @keyup.enter="submit">
        <el-form-item>
          <el-input v-model="form.username" placeholder="用户名" size="large" prefix-icon="User" />
        </el-form-item>
        <el-form-item>
          <el-input v-model="form.password" type="password" placeholder="密码" size="large"
                    prefix-icon="Lock" show-password />
        </el-form-item>
      </el-form>

      <el-button type="primary" size="large" style="width:100%" :loading="loading" @click="submit">
        {{ mode === 'login' ? '登录' : '注册并登录' }}
      </el-button>

      <div class="tip">演示账号：<b>demo</b> / 密码：<b>123456</b></div>
    </div>

    <div class="features">
      <div class="feature"><span class="num">01</span><div><b>可信执行环境</b><p>密钥在 Enclave 内由硬件密封，明文永不落盘</p></div></div>
      <div class="feature"><span class="num">02</span><div><b>AES-256-GCM</b><p>认证加密同时保证机密性与完整性</p></div></div>
      <div class="feature"><span class="num">03</span><div><b>全链路审计</b><p>上传、下载、删除操作全程留痕</p></div></div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '../api'
import { User, Lock } from '@element-plus/icons-vue'

const router = useRouter()
const mode = ref('login')
const loading = ref(false)
const form = reactive({ username: '', password: '' })

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    const res = mode.value === 'login'
      ? await authApi.login({ username: form.username, password: form.password })
      : await authApi.register({ username: form.username, password: form.password })
    localStorage.setItem('sv_token', res.data.token)
    localStorage.setItem('sv_username', res.data.username)
    localStorage.setItem('sv_role', res.data.role || 'USER')
    if (res.data.quotaBytes) localStorage.setItem('sv_quota', String(res.data.quotaBytes))
    localStorage.setItem('sv_tee', res.data.enclaveEnabled ? '1' : '0')
    ElMessage.success(mode.value === 'login' ? '登录成功' : '注册成功')
    router.push('/files')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page { min-height: 100%; display: flex; align-items: center; justify-content: center; gap: 80px; padding: 40px; }
.login-card { width: 400px; background: #fff; padding: 40px; border-radius: 16px; box-shadow: 0 8px 32px rgba(0,0,0,.08); }
.brand { text-align: center; margin-bottom: 20px; }
.brand-icon { width: 56px; height: 56px; border-radius: 14px; background: #1f6feb; color: #fff; font-size: 20px; font-weight: 700; line-height: 56px; margin: 0 auto 14px; }
.brand h1 { font-size: 22px; margin: 0 0 6px; color: #1a1a1a; }
.brand p { font-size: 13px; color: #888; margin: 0; }
.tabs :deep(.el-tabs__nav-wrap::after) { display: none; }
.tip { text-align: center; font-size: 12px; color: #999; margin-top: 18px; }
.features { width: 320px; }
.feature { display: flex; gap: 16px; padding: 20px 0; border-bottom: 1px solid #e8eaed; }
.feature .num { color: #1f6feb; font-size: 15px; font-weight: 700; }
.feature b { font-size: 15px; color: #222; }
.feature p { font-size: 13px; color: #777; margin: 6px 0 0; line-height: 1.6; }
</style>
