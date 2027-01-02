<script setup lang="ts">
import { reactive, ref, computed } from 'vue'
import { useRouter } from 'vue-router'
import PageHeaderHero from '@/components/layout/PageHeaderHero.vue'
import { useAuthStore } from '@/stores/auth'
import { extractApiError } from '@/api/http'

const router = useRouter()
const authStore = useAuthStore()

const mustChange = computed(() => authStore.currentUser?.mustChangePassword ?? false)

const form = reactive({
  currentPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const loading = ref(false)
const errorMsg = ref('')
const successMsg = ref('')

async function handleChangePassword() {
  errorMsg.value = ''
  successMsg.value = ''

  if (!form.currentPassword.trim() || !form.newPassword.trim() || !form.confirmPassword.trim()) {
    errorMsg.value = '请填写所有密码字段'
    return
  }

  if (form.newPassword.length < 8 || !/\p{L}/u.test(form.newPassword) || !/\p{Nd}/u.test(form.newPassword)) {
    errorMsg.value = '新密码至少 8 位，且需包含字母和数字'
    return
  }

  if (form.newPassword !== form.confirmPassword) {
    errorMsg.value = '两次输入的新密码不一致'
    return
  }

  if (form.currentPassword === form.newPassword) {
    errorMsg.value = '新密码不能与当前密码相同'
    return
  }

  loading.value = true
  try {
    await authStore.changePassword({
      currentPassword: form.currentPassword,
      newPassword: form.newPassword,
    })
    form.currentPassword = ''
    form.newPassword = ''
    form.confirmPassword = ''
    successMsg.value = '密码修改成功'

    if (mustChange.value) {
      setTimeout(() => {
        router.push(authStore.homePath)
      }, 1200)
    }
  } catch (err) {
    errorMsg.value = extractApiError(err, '修改密码失败')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="settings-page">
    <PageHeaderHero eyebrow="账号安全" title="系统设置" description="查看当前登录账号，管理登录密码。" />

    <!-- 强制修改密码提示 -->
    <div v-if="mustChange" class="must-change-banner">
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none">
        <circle cx="12" cy="12" r="10" stroke="currentColor" stroke-width="1.5"/>
        <path d="M12 8V12" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/>
        <circle cx="12" cy="16" r="0.5" fill="currentColor" stroke="none"/>
      </svg>
      <span>出于安全考虑，您需要先修改密码后才能继续使用系统</span>
    </div>

    <div class="settings-grid">
      <section v-if="authStore.currentUser" class="settings-card profile">
        <div class="avatar" aria-hidden="true">{{ authStore.currentUser.userCode.slice(0, 1).toUpperCase() }}</div>
        <h2 class="card-title">{{ authStore.currentUser.displayName }}</h2>
        <span v-if="!authStore.isAdmin || authStore.currentUser.displayName !== '系统管理员'">{{ authStore.isAdmin ? '系统管理员' : '普通用户' }}</span>
        <dl>
          <div><dt>用户名</dt><dd>{{ authStore.currentUser.userCode }}</dd></div>
          <div><dt>用户 ID</dt><dd>{{ authStore.currentUser.userId }}</dd></div>
        </dl>
      </section>
      <section class="settings-card">
        <h2 class="card-title">修改密码</h2>
        <form class="password-form" @submit.prevent="handleChangePassword">
          <div class="input-group">
            <label for="currentPassword">当前密码</label>
            <input
              id="currentPassword"
              v-model="form.currentPassword"
              type="password"
              placeholder="输入当前密码"
              autocomplete="current-password"
            />
          </div>
          <div class="input-group">
            <label for="newPassword">新密码</label>
            <input
              id="newPassword"
              v-model="form.newPassword"
              type="password"
              placeholder="至少 8 位，包含字母和数字"
              autocomplete="new-password"
            />
          </div>
          <div class="input-group">
            <label for="confirmPassword">确认新密码</label>
            <input
              id="confirmPassword"
              v-model="form.confirmPassword"
              type="password"
              placeholder="再次输入新密码"
              autocomplete="new-password"
            />
          </div>

          <p v-if="errorMsg" class="form-error">{{ errorMsg }}</p>
          <p v-if="successMsg" class="form-success">{{ successMsg }}</p>

          <button type="submit" class="btn-submit" :disabled="loading">
            <span v-if="!loading">保存修改</span>
            <span v-else>保存中...</span>
          </button>
        </form>
      </section>
    </div>
  </div>
</template>

<style scoped>
.settings-grid {
  display: grid;
  grid-template-columns: minmax(250px, 1fr) minmax(320px, 1.7fr);
  align-items: start;
  gap: 22px;

}
.settings-card.profile { background: linear-gradient(180deg, #f0f4ff, white 140px); }
.profile { text-align: center; overflow-wrap: anywhere; }
.avatar {
  display: grid;
  place-items: center;
  margin: 0 auto 14px;
  width: 62px;
  height: 62px;
  border-radius: 50%;
  background: var(--brand-gradient);
  box-shadow: 0 4px 14px #2963f226;
  color: white;
  font-size: 26px;
  font-weight: 700;
}
.profile .card-title { margin-bottom: 6px; }
.profile span { font-size: 13px; color: var(--brand-primary-dark); }
.profile dl { border-top: 1px solid var(--border-default); padding-top: 12px; margin-top: 22px; }
.profile dl div { display: flex; justify-content: space-between; gap: 12px; padding: 6px 0; font-size: 14px; }
.profile dt { flex: none; color: var(--text-muted); }
.profile dd { text-align: right; }

/* ── 强制修改密码横幅 ── */
.must-change-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 18px;
  background: linear-gradient(135deg, rgba(245, 158, 11, 0.08), rgba(245, 158, 11, 0.03));
  border: 1px solid rgba(245, 158, 11, 0.2);
  border-radius: var(--radius-sm);
  color: #b45309;
  font-size: 14px;
  font-weight: 500;
  margin-bottom: 24px;
}
.must-change-banner svg {
  flex-shrink: 0;
  color: #f59e0b;
}

/* ── 设置卡片 ── */
.settings-card {
  min-width: 0;
  background: var(--surface-white);
  border: 1px solid var(--border-default);
  border-radius: var(--radius-lg);
  padding: clamp(20px, 2vw, 32px);
}

.card-title {
  font-size: 17px;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 22px;
}

/* ── 表单 ── */
.password-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.input-group {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.input-group label {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
}

.input-group input {
  padding: 10px 13px;
  border: 1.5px solid var(--border-default);
  border-radius: var(--radius-sm);
  font-size: 14px;
  font-family: inherit;
  color: var(--text-primary);
  background: var(--surface-white);
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
  outline: none;
}

.input-group input::placeholder {
  color: #94a3b8;
}

.input-group input:focus {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 3px rgba(74, 144, 217, 0.1);
}

.form-error {
  font-size: 13px;
  color: var(--el-color-danger);
  margin: 0;
}

.form-success {
  font-size: 13px;
  color: var(--el-color-success);
  margin: 0;
}

.btn-submit {
  padding: 11px 24px;
  border-radius: var(--radius-sm);
  background: var(--brand-gradient);
  color: #fff;
  font-size: 14px;
  font-weight: 600;
  transition: all 0.2s ease;
  box-shadow: 0 4px 14px rgba(74, 144, 217, 0.25);
  margin-top: 4px;
}

.btn-submit:hover:not(:disabled) {
  box-shadow: 0 6px 20px rgba(74, 144, 217, 0.35);
  transform: translateY(-1px);
}

.btn-submit:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
@media (max-width: 920px) {
  .settings-grid { grid-template-columns: minmax(0, 1fr); gap: 16px; }
  .profile { display: grid; grid-template-columns: 48px minmax(0, 1fr); align-items: center; column-gap: 14px; text-align: left; }
  .profile .card-title { margin: 0; }
  .profile .card-title:has(+ dl) { grid-row: span 2; }
  .avatar { grid-row: span 2; margin: 0; width: 48px; height: 48px; font-size: 20px; }
  .profile dl { grid-column: 1 / -1; margin-top: 14px; padding-top: 8px; }
  .profile dl div { padding-block: 3px; }
}
</style>
