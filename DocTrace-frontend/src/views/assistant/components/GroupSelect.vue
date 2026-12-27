<script setup lang="ts">
import type { VisibleGroup } from '@/stores/app'
defineProps<{ groups: VisibleGroup[] }>()
const groupId = defineModel<number | null>({ required: true })
</script>

<template>
  <select v-model="groupId" aria-label="选择知识库" :class="{ 'is-empty': groupId === null }">
    <option :value="null" disabled>选择知识库…</option>
    <option v-for="g in groups" :key="g.groupId" :value="g.groupId">
      {{ g.groupName }} · {{ g.relation === 'OWNER' ? '管理员' : '成员' }}
    </option>
  </select>
</template>
