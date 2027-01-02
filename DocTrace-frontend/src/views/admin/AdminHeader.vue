<script setup lang="ts">
import PageHeaderHero from '@/components/layout/PageHeaderHero.vue'

defineProps<{
  title: string
  description: string
  busy?: boolean
  onRefresh?: () => void
}>()
</script>

<template>
  <PageHeaderHero class="admin-header" eyebrow="系统管理" :title="title" :description="description">
    <template v-if="$slots.actions || onRefresh" #actions>
      <slot name="actions">
        <button type="button" class="refresh" :disabled="busy" @click="onRefresh">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" d="M3 4v6h6M21 20v-6h-6M4 10a8.3 8.3 0 0 1 15.6-2M20 14a8.3 8.3 0 0 1-15.6 2" />
          </svg>
          刷新
        </button>
      </slot>
    </template>
  </PageHeaderHero>
</template>

<style scoped>
.admin-header { margin-bottom: 20px; }
.refresh {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 9px 16px;
  border: 1px solid #dce4f8;
  border-radius: 10px;
  color: var(--brand-primary-dark);
  background: white;
  font-size: 14px;
  font-weight: 600;
  box-shadow: var(--shadow-xs);
  transition: border-color .18s, box-shadow .18s;
}
.refresh:hover:enabled { border-color: var(--brand-primary-light); box-shadow: var(--shadow-sm); }
.refresh:disabled { opacity: .6; }
@media (max-width: 1000px) {
  .admin-header:has(.refresh) :deep(.page-header-hero__copy) { width: 100%; }
  .admin-header:has(.refresh) :deep(.page-header-hero__title) { padding-right: 85px; }
  .admin-header:has(.refresh) :deep(.page-header-hero__actions) { position: absolute; right: 16px; top: 18px; width: auto; }
  .refresh { padding: 7px 12px; }
}
</style>
