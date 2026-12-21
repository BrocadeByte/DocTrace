<script setup lang="ts">
import GroupFormDialog from './GroupFormDialog.vue'

const visible = defineModel<boolean>('visible', { required: true })
const error = defineModel<string>('error', { required: true })
defineProps<{ loading: boolean }>()
const emit = defineEmits<{
  submit: [payload: { name: string; description?: string }]
}>()
</script>

<template>
  <GroupFormDialog
    v-model:visible="visible" v-model:error="error"
    kind="create" :loading="loading"
    @submit="(name, description) => emit('submit', { name, description: description || undefined })"
  />
</template>
