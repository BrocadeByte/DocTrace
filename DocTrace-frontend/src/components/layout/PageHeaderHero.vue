<script setup lang="ts">
defineProps<{
  eyebrow: string
  title: string
  description: string
}>()
</script>

<template>
  <header class="page-header-hero">
    <div class="page-header-hero__copy">
      <p class="page-header-hero__eyebrow">{{ eyebrow }}</p>
      <h1 class="page-header-hero__title">{{ title }}</h1>
      <p class="page-header-hero__desc">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="page-header-hero__actions">
      <slot name="actions" />
    </div>
  </header>
</template>

<style scoped>
.page-header-hero {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
  position: relative;
  isolation: isolate;
  padding: 18px 24px;
  border: 1px solid #dfe7f9;
  border-radius: var(--radius-lg);
  background: linear-gradient(110deg, #fff, #eaf3ff 56%, #edecff);
}

.page-header-hero::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  background: radial-gradient(#819af270 1px, transparent 1px) center / 16px 16px;
  mask-image: linear-gradient(100deg, transparent 20%, black 62%, transparent);
}

.page-header-hero__copy {
  min-width: 0;
}

.page-header-hero__eyebrow {
  margin: 0 0 4px;
  font-size: 0.72rem;
  font-weight: 600;
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: var(--brand-primary);
}

.page-header-hero__title {
  margin: 0;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: 1.5rem;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.2;
}

.page-header-hero__desc {
  margin: 6px 0 0;
  font-size: 0.88rem;
  color: var(--text-secondary);
  line-height: 1.6;
  max-width: 44rem;
}

.page-header-hero__actions {
  flex: none;
  display: flex;
  align-items: center;
  gap: 12px;
}

@media (max-width: 1000px) {
  .page-header-hero {
    padding: 16px;
    flex-direction: column;
    align-items: flex-start;
  }

  .page-header-hero__actions {
    width: 100%;
    flex-wrap:wrap;
  }
}
</style>
