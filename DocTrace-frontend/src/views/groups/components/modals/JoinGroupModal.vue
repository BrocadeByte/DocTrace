<script setup lang="ts">
import GroupFormDialog from './GroupFormDialog.vue'

const visible = defineModel<boolean>('visible', { required: true })
const error = defineModel<string>('error', { required: true })
defineProps<{ loading: boolean }>()
const emit = defineEmits<{
  submit: [groupCode: string]
}>()
</script>

<template>
  <GroupFormDialog
    v-model:visible="visible" v-model:error="error"
    kind="join" :loading="loading"
    @submit="code => emit('submit', code)"
  />
</template>
