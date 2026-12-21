<script setup lang="ts">
defineProps<{ count: number; expanded?: boolean }>()
</script>

<template>
  <details :open="expanded" class="sources">
    <summary>
      <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" aria-hidden="true">
        <path d="M12 6Q8 3 2 5v14q6-2 10 1 4-3 10-1V5q-6-2-10 1v14"/>
      </svg>
      查看来源 <span>{{ count }}</span>
      <svg class="arrow" width="14" height="14" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8"><path d="m5 8 5 5 5-5"/></svg>
    </summary>
    <slot />
  </details>
</template>

<style scoped>
.sources { margin-top:9px; min-width:0; }
summary { list-style:none; width:fit-content; display:flex; align-items:center; gap:6px; color:var(--brand-primary-dark); font-weight:550; font-size:12px; cursor:pointer; padding:4px 6px; border-radius:7px; }
summary::-webkit-details-marker { display:none; }
summary:hover { background:var(--surface-accent); }
summary span { background:#e5e9fc; padding:0 6px; border-radius:6px; }
[open] .arrow { transform:rotate(180deg); }
</style>
