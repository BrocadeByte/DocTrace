<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  acceptInvitation,
  approveJoinRequest,
  createGroup,
  createInvitation,
  fetchMyJoinRequests,
  fetchMySentInvitations,
  fetchGroupMembers,
  fetchGroups,
  fetchOwnerJoinRequests,
  leaveGroup,
  rejectInvitation,
  rejectJoinRequest,
  removeGroupMember,
  submitJoinRequest,
  type GroupItem,
  type GroupMemberItem,
  type JoinRequestItem,
  type MySentInvitationItem,
  type OwnerJoinRequestItem,
} from '@/api/group'
import { extractApiError } from '@/api/http'
import PageHeaderHero from '@/components/layout/PageHeaderHero.vue'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'
import GroupStatsBar from './components/GroupStatsBar.vue'
import InvitationsTab from './components/InvitationsTab.vue'
import OwnedGroupsTab from './components/OwnedGroupsTab.vue'
import JoinedGroupsTab from './components/JoinedGroupsTab.vue'
import MyRequestsTab from './components/MyRequestsTab.vue'
import CreateGroupModal from './components/modals/CreateGroupModal.vue'
import JoinGroupModal from './components/modals/JoinGroupModal.vue'
import GroupManageModal from './components/modals/GroupManageModal.vue'

const appStore = useAppStore()
const authStore = useAuthStore()

// ── Core data ──
const ownedGroups = computed(() => appStore.ownedGroups)
const joinedGroups = computed(() => appStore.joinedGroups)
const pendingInvitations = computed(() => appStore.pendingInvitations)
const myJoinRequests = ref<JoinRequestItem[]>([])
const mySentInvitations = ref<MySentInvitationItem[]>([])

// ── Lazily loaded data ──
const groupMembers = ref<GroupMemberItem[]>([])
const ownerJoinRequests = ref<OwnerJoinRequestItem[]>([])

// ── UI state ──
const activeTab = ref<'invitations' | 'owned' | 'joined' | 'requests'>('invitations')
const isInitialLoading = ref(true)
// 表单错误只在对应弹窗内展示，页面级错误和成功通知独立处理。
const createError = ref('')
const joinError = ref('')
const error = ref('')

// ── Modal visibility ──
const showCreateModal = ref(false)
const showJoinModal = ref(false)
const showManageModal = ref(false)
watch(showCreateModal, () => { createError.value = '' })
watch(showJoinModal, () => { joinError.value = '' })
watch(showManageModal, () => { error.value = '' })
const manageMode = ref<'owner' | 'member'>('member')
const focusedGroup = ref<GroupItem | null>(null)

// ── Action loading ──
const actionIds = reactive({
  invitation: new Set<number>(),
  joinRequest: new Set<number>(),
  leaving: new Set<number>(),
  removing: new Set<string>(),
})
const isCreating = ref(false)
const isJoining = ref(false)
const isInviting = ref(false)
const isMembersLoading = ref(false)
const isRequestsLoading = ref(false)
const inviteError = ref('')

const currentUserIdLabel = computed(() => authStore.currentUser?.userId?.toString() ?? '--')
const totalRequestCount = computed(() => myJoinRequests.value.length + mySentInvitations.value.length)

function computeDefaultTab() {
  if (pendingInvitations.value.length > 0) return 'invitations'
  if (ownedGroups.value.length > 0) return 'owned'
  return 'joined'
}

// ── Lifecycle ──
watch(
  () => authStore.currentUser?.userId,
  () => { void loadInitialData() },
  { immediate: true },
)

async function loadInitialData() {
  isInitialLoading.value = true
  error.value = ''
  try {
    const [result, requests, sent] = await Promise.all([fetchGroups(), fetchMyJoinRequests(), fetchMySentInvitations()])
    appStore.applyGroupQueryResult(result)
    myJoinRequests.value = requests
    mySentInvitations.value = sent
    activeTab.value = computeDefaultTab()
  } catch (err) {
    error.value = extractApiError(err, '加载协作小组数据失败')
  } finally {
    isInitialLoading.value = false
  }
}

async function refreshWorkspace() {
  try {
    const [result, requests, sent] = await Promise.all([fetchGroups(), fetchMyJoinRequests(), fetchMySentInvitations()])
    appStore.applyGroupQueryResult(result)
    myJoinRequests.value = requests
    mySentInvitations.value = sent
  } catch (err) {
    error.value = extractApiError(err, '刷新数据失败')
  }
}

// ── Tab switching ──
function handleSelectTab(tab: string) {
  activeTab.value = tab as 'invitations' | 'owned' | 'joined' | 'requests'
  error.value = ''
}

// ── Invitations ──
async function handleAcceptInvitation(invitationId: number) {
  const invitation = pendingInvitations.value.find((i) => i.invitationId === invitationId)
  actionIds.invitation.add(invitationId)
  error.value = ''
  try {
    await acceptInvitation(invitationId)
    ElMessage.success('已接受邀请，该小组已加入「我加入的组」。')
    await refreshWorkspace()
    if (invitation && joinedGroups.value.length > 0) {
      activeTab.value = 'joined'
    }
  } catch (err) {
    error.value = extractApiError(err, '接受邀请失败')
  } finally {
    actionIds.invitation.delete(invitationId)
  }
}

async function handleRejectInvitation(invitationId: number) {
  actionIds.invitation.add(invitationId)
  error.value = ''
  try {
    await rejectInvitation(invitationId)
    ElMessage.success('已拒绝邀请。')
    await refreshWorkspace()
  } catch (err) {
    error.value = extractApiError(err, '拒绝邀请失败')
  } finally {
    actionIds.invitation.delete(invitationId)
  }
}

// ── Create group ──
async function handleCreateGroup(payload: { name: string; description?: string }) {
  if (isCreating.value) return
  createError.value = ''
  isCreating.value = true
  error.value = ''
  try {
    const groupId = await createGroup(payload)
    showCreateModal.value = false
    await refreshWorkspace()
    activeTab.value = 'owned'
    ElMessage.success(`已创建小组「${payload.name}」。`)
    appStore.setCurrentGroupId(groupId)
  } catch (err) {
    createError.value = extractApiError(err, '创建小组失败')
  } finally {
    isCreating.value = false
  }
}

// ── Join group ──
async function handleSubmitJoinRequest(groupCode: string) {
  if (isJoining.value) return
  isJoining.value = true
  joinError.value = ''
  error.value = ''
  try {
    await submitJoinRequest(groupCode)
  } catch (err) {
    joinError.value = extractApiError(err, '提交加入申请失败')
    return
  } finally {
    isJoining.value = false
  }

  // 申请已经成功，刷新失败时不能诱导用户再次提交。
  showJoinModal.value = false
  ElMessage.success('申请已提交，请等待小组管理员审批')
  activeTab.value = 'requests'
  await refreshWorkspace()
}

// ── Manage group ──
async function openManageModal(groupId: number, mode: 'owner' | 'member') {
  const group = mode === 'owner'
    ? ownedGroups.value.find((g) => g.groupId === groupId)
    : joinedGroups.value.find((g) => g.groupId === groupId)
  if (!group) return

  focusedGroup.value = group
  manageMode.value = mode
  showManageModal.value = true
  groupMembers.value = []
  ownerJoinRequests.value = []

  if (mode === 'owner') {
    await Promise.all([loadMembers(groupId), loadJoinRequests(groupId)])
  }
}

async function loadMembers(groupId: number) {
  isMembersLoading.value = true
  try {
    groupMembers.value = await fetchGroupMembers(groupId)
  } catch (err) {
    groupMembers.value = []
    error.value = extractApiError(err, '加载成员失败')
  } finally {
    isMembersLoading.value = false
  }
}

async function loadJoinRequests(groupId: number) {
  isRequestsLoading.value = true
  try {
    ownerJoinRequests.value = await fetchOwnerJoinRequests(groupId)
  } catch (err) {
    ownerJoinRequests.value = []
    error.value = extractApiError(err, '加载加入申请失败')
  } finally {
    isRequestsLoading.value = false
  }
}

// ── Invite member ──
async function handleInviteMember(userId: number) {
  if (!focusedGroup.value || isInviting.value) return
  isInviting.value = true
  inviteError.value = ''
  try {
    await createInvitation(focusedGroup.value.groupId, userId)
    ElMessage.success(`已向用户 #${userId} 发出邀请。`)
  } catch (err) {
    inviteError.value = extractApiError(err, '发起邀请失败')
  } finally {
    isInviting.value = false
  }
}

// ── Remove member ──
async function handleRemoveMember(userId: number) {
  if (!focusedGroup.value) return
  const key = `${focusedGroup.value.groupId}:${userId}`
  actionIds.removing.add(key)
  error.value = ''
  try {
    await removeGroupMember(focusedGroup.value.groupId, userId)
    await loadMembers(focusedGroup.value.groupId)
    ElMessage.success(`已移除成员 #${userId}。`)
    await refreshWorkspace()
  } catch (err) {
    error.value = extractApiError(err, '移除成员失败')
  } finally {
    actionIds.removing.delete(key)
  }
}

// ── Join requests ──
async function handleApproveRequest(requestId: number) {
  if (!focusedGroup.value) return
  actionIds.joinRequest.add(requestId)
  error.value = ''
  try {
    await approveJoinRequest(focusedGroup.value.groupId, requestId)
    await loadJoinRequests(focusedGroup.value.groupId)
    await loadMembers(focusedGroup.value.groupId)
    ElMessage.success('已通过加入申请。')
    await refreshWorkspace()
  } catch (err) {
    error.value = extractApiError(err, '通过申请失败')
  } finally {
    actionIds.joinRequest.delete(requestId)
  }
}

async function handleRejectRequest(requestId: number) {
  if (!focusedGroup.value) return
  actionIds.joinRequest.add(requestId)
  error.value = ''
  try {
    await rejectJoinRequest(focusedGroup.value.groupId, requestId)
    await loadJoinRequests(focusedGroup.value.groupId)
    ElMessage.success('已拒绝加入申请。')
  } catch (err) {
    error.value = extractApiError(err, '拒绝申请失败')
  } finally {
    actionIds.joinRequest.delete(requestId)
  }
}

// ── Leave group ──
async function handleLeaveGroup(groupId: number) {
  const group = joinedGroups.value.find((g) => g.groupId === groupId)
  if (!group) return

  try {
    await ElMessageBox.confirm(
      `确定要退出「${group.groupName}」吗？退出后你将无法访问该小组的文档和问答。`,
      '确认退出',
      { confirmButtonText: '退出', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return // user cancelled
  }

  actionIds.leaving.add(groupId)
  error.value = ''
  try {
    await leaveGroup(groupId)
    showManageModal.value = false
    ElMessage.success(`已退出小组「${group.groupName}」。`)
    await refreshWorkspace()
  } catch (err) {
    error.value = extractApiError(err, '退出小组失败')
  } finally {
    actionIds.leaving.delete(groupId)
  }
}
</script>

<template>
  <div class="groups-page">
    <!-- Hero -->
    <PageHeaderHero
      eyebrow="协作小组"
      title="我的小组"
      :description="isInitialLoading ? '正在加载协作空间数据...' : '管理小组、成员和知识库访问权限。'"
    >
      <template #actions>
        <div class="groups-toolbar">
          <span class="my-id">我的 ID {{ currentUserIdLabel }}</span>
          <button class="modern-action-btn modern-action-btn--primary" @click="showCreateModal = true">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M12 4v16m8-8H4" />
            </svg>
            创建小组
          </button>
          <button class="modern-action-btn" @click="showJoinModal = true">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2">
              <path stroke-linecap="round" stroke-linejoin="round" d="M18 9v3m0 0v3m0-3h3m-3 0h-3m-2-5a4 4 0 11-8 0 4 4 0 018 0zM3 20a6 6 0 0112 0v1H3v-1z" />
            </svg>
            加入小组
          </button>
        </div>
      </template>
    </PageHeaderHero>

    <el-alert v-if="error && !showManageModal" :title="error" type="error" show-icon @close="error = ''" />

    <!-- Loading -->
    <div v-if="isInitialLoading" class="groups-loading">
      <div class="spinner"></div>
      <p>正在加载协作空间...</p>
    </div>

    <template v-else>
      <!-- Stats bar -->
      <GroupStatsBar
        :owned-count="ownedGroups.length"
        :joined-count="joinedGroups.length"
        :invitation-count="pendingInvitations.length"
        :request-count="totalRequestCount"
        :active-tab="activeTab"
        @select-tab="handleSelectTab"
      />

      <!-- Tab content -->
      <div class="groups-tab-content">
        <h2 class="tab-title">{{ { owned: '我拥有的组', joined: '我加入的组', invitations: '待处理邀请', requests: '我的申请' }[activeTab] }}</h2>
        <InvitationsTab
          v-if="activeTab === 'invitations'"
          :items="pendingInvitations"
          :action-ids="actionIds.invitation"
          @accept="handleAcceptInvitation"
          @reject="handleRejectInvitation"
        />
        <OwnedGroupsTab
          v-if="activeTab === 'owned'"
          :items="ownedGroups"
          @manage="(id: number) => openManageModal(id, 'owner')"
        />
        <JoinedGroupsTab
          v-if="activeTab === 'joined'"
          :items="joinedGroups"
          :leaving-ids="actionIds.leaving"
          @view="(id: number) => openManageModal(id, 'member')"
          @leave="handleLeaveGroup"
        />
        <MyRequestsTab
          v-if="activeTab === 'requests'"
          :items="myJoinRequests"
          :sent-invitations="mySentInvitations"
        />
      </div>
    </template>

    <!-- Modals -->
    <CreateGroupModal
      v-model:visible="showCreateModal"
      :loading="isCreating"
      v-model:error="createError"
      @submit="handleCreateGroup"
    />
    <JoinGroupModal
      v-model:visible="showJoinModal"
      :loading="isJoining"
      v-model:error="joinError"
      @submit="handleSubmitJoinRequest"
    />
    <GroupManageModal
      v-model:visible="showManageModal"
      v-model:invite-error="inviteError"
      :mode="manageMode"
      v-model:error="error"
      :group="focusedGroup"
      :members="groupMembers"
      :requests="ownerJoinRequests"
      :is-members-loading="isMembersLoading"
      :is-requests-loading="isRequestsLoading"
      :is-inviting="isInviting"
      :removing-keys="actionIds.removing"
      :request-action-ids="actionIds.joinRequest"
      @remove-member="handleRemoveMember"
      @approve-request="handleApproveRequest"
      @reject-request="handleRejectRequest"
      @invite-member="handleInviteMember"
      @leave-group="() => { if (focusedGroup) handleLeaveGroup(focusedGroup.groupId) }"
    />
  </div>
</template>

<style scoped>
/* Loading */
.groups-loading {
  text-align: center;
  padding: 80px 24px;
}

.groups-loading p {
  margin-top: 16px;
  font-size: 0.9rem;
  color: var(--text-muted);
}

.spinner {
  width: 32px;
  height: 32px;
  margin: 0 auto;
  border: 3px solid var(--surface-muted);
  border-top-color: var(--brand-primary);
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.my-id { align-self:center; color:var(--text-muted); font-size:13px; }
/* Toolbar */
.groups-toolbar {
  display: flex;
  gap: 12px;
  flex-wrap:wrap;
}

/* Modern Action Buttons */
.modern-action-btn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 16px;
  border-radius: var(--radius-sm);
  font-size: 0.9rem;
  font-weight: 600;
  border: 1px solid var(--border-default);
  background: var(--surface-white);
  color: var(--text-secondary);
  cursor: pointer;
  transition: all 0.2s ease;
}

.modern-action-btn:hover {
  color: var(--text-primary);
  border-color: var(--text-muted);
  background: var(--surface-subtle);
}

.modern-action-btn--primary {
  background: var(--brand-gradient);
  box-shadow: 0 4px 10px #3e5bfd24;
  border-color: transparent;
  color: #fff;
}

.modern-action-btn--primary:hover {
  background: var(--brand-primary-dark);
  border-color: var(--brand-primary-dark);
  color: #fff;
}

.groups-tab-content {
  min-height: 200px;
}
.tab-title { font-size: 17px; margin-bottom: 16px; }
@media (max-width: 480px) {
  .groups-toolbar { gap: 8px; }
  .modern-action-btn { font-size: 13px; padding: 8px; gap: 4px; }
  .my-id { width: 100%; }
}
</style>
