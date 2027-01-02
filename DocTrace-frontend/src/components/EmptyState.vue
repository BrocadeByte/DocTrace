<script setup lang="ts">
defineProps<{
  title: string
  description?: string
}>()
</script>

<template>
  <div class="empty-state">
    <div class="empty-state__icon">
      <slot name="icon">
        <img src="@/assets/folder.svg" width="164" alt="" />
      </slot>
    </div>
    <h3>{{ title }}</h3>
    <p v-if="description">{{ description }}</p>
    <slot></slot>
  </div>
</template>

<style scoped>
.empty-state {
  text-align: center;
  padding: 40px 20px 52px;
  border: 1px solid var(--border-default);
  border-radius: var(--radius-lg);
  background: radial-gradient(ellipse at 50% 0%, #f0f6ff, transparent 64%), white;
  animation: fade-in-up .35s ease-out;
}

.empty-state__icon {
  display: flex;
  justify-content: center;
  margin-bottom: 12px;
}

.empty-state h3 {
  margin: 0 0 8px;
  font-size: 1.05rem;
  color: var(--text-primary);
}

.empty-state p {
  margin: 0 auto;
  max-width: 460px;
  text-wrap: balance;
  font-size: 0.88rem;
  color: var(--text-secondary);
  line-height: 1.6;
}
</style>
