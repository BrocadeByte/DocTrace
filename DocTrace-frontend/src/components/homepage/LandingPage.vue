<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { safeLink, imageUrl, type Homepage, type Section, type Item } from '@/types/homepage'

const props = defineProps<{ page: Homepage; preview: boolean }>()
const emit = defineEmits<{ login: [] }>()
const root = ref<HTMLElement>()
const site = computed(() => props.page.site)
const sections = computed(() => props.page.sections.filter(s => s.enabled))
const theme = computed(() => {
  const color = site.value.primary
  if (color === '#5258d9') return {}
  return {
    '--brand-primary': color,
    '--brand-primary-light': 'color-mix(in srgb, var(--brand-primary), white 20%)',
    '--brand-primary-dark': 'color-mix(in srgb, var(--brand-primary), black 20%)',
    '--surface-accent': 'color-mix(in srgb, var(--brand-primary), white 92%)',
  }
})
const background = computed(() => {
  const value = site.value.background
  if (/^#[a-f0-9]{6}$/i.test(value)) return { background: value }
  if (imageUrl(value)) return { backgroundImage: 'url("' + value.replaceAll('"', '%22') + '")', backgroundSize: 'cover', backgroundPosition: 'center' }
  return {}
})

function links(section: Section) {
  return section.items.filter(({ href }) => !href.startsWith('#') || href === '#' || sections.value.some(s => '#' + s.id === href))
}
function columns(section: Section) {
  const groups = new Map<string, Item[]>()
  for (const entry of links(section)) {
    if (entry.bottom) continue
    const group = groups.get(entry.group) ?? []
    group.push(entry)
    groups.set(entry.group, group)
  }
  return groups
}

let observer: IntersectionObserver | undefined
onMounted(() => {
  if (props.preview || !window.IntersectionObserver) return
  observer = new IntersectionObserver(entries => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue
      entry.target.classList.add('is-visible')
      observer?.unobserve(entry.target)
    }
  })
  root.value?.querySelectorAll('.scroll-reveal').forEach(el => observer?.observe(el))
})
onUnmounted(() => observer?.disconnect())

// 图标只使用内置 SVG，管理员填写的所有文案都按文本渲染。
const featureIcons = [
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><path d="M12 2L2 7L12 12L22 7L12 2Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round"/><path d="M2 17L12 22L22 17" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><circle cx="11" cy="11" r="7" stroke="currentColor" stroke-width="1.5"/><path d="M19 19L16 16" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="1.5"/><path d="M8.5 12C8.5 10.067 10.067 8.5 12 8.5C13.933 8.5 15.5 10.067 15.5 12C15.5 13.933 13.933 15.5 12 15.5C10.067 15.5 8.5 13.933 8.5 12Z" stroke="currentColor" stroke-width="1.5"/></svg>`,
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><circle cx="9" cy="6" r="3" stroke="currentColor" stroke-width="1.5"/><circle cx="15" cy="6" r="3" stroke="currentColor" stroke-width="1.5"/><path d="M3 18V17C3 14.7909 4.79086 13 7 13H11C13.2091 13 15 14.7909 15 17V18" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/><path d="M15 13H17C19.2091 13 21 14.7909 21 17V18" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><path d="M8 3H5C3.89543 3 3 3.89543 3 5V8M21 8V5C21 3.89543 20.1046 3 19 3H16M3 16V19C3 20.1046 3.89543 21 5 21H8M16 21H19C20.1046 21 21 20.1046 21 19V16" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
  `<svg width="22" height="22" viewBox="0 0 24 24" fill="none"><rect x="3" y="3" width="18" height="18" rx="4" stroke="currentColor" stroke-width="1.5"/><path d="M12 7V12L15 14" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
]
const caseIcons = [
  `<svg width="28" height="28" viewBox="0 0 24 24" fill="none"><path d="M13 2L4 14H11L11 22L20 10H13L13 2Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round"/></svg>`,
  `<svg width="28" height="28" viewBox="0 0 24 24" fill="none"><rect x="2" y="4" width="20" height="16" rx="3" stroke="currentColor" stroke-width="1.5"/><path d="M12 9V15M9 12H15" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
  `<svg width="28" height="28" viewBox="0 0 24 24" fill="none"><path d="M4 7L12 3L20 7L12 11L4 7Z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round"/><path d="M6 10V16C6 16 8 19 12 19C16 19 18 16 18 16V10" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  `<svg width="28" height="28" viewBox="0 0 24 24" fill="none"><rect x="2" y="2" width="20" height="20" rx="3" stroke="currentColor" stroke-width="1.5"/><path d="M8 8H16M8 12H16M8 16H12" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/></svg>`,
]

</script>

<template>
  <div ref="root" class="landing" :class="{ preview, 'has-nav': sections[0]?.type === 'nav' }" :style="theme">
    <template v-for="s in sections" :key="s.id">
      <!-- ════════ Navbar ════════ -->
      <header v-if="s.type === 'nav'" :id="s.id" :class="['navbar', { pinned: sections[0] === s }]">
        <div class="nav-inner container">
          <a href="/" class="nav-brand">
            <img v-if="imageUrl(site.logo)" :src="site.logo" alt="" class="brand-image" />
            <svg v-else width="28" height="28" viewBox="0 0 32 32" fill="none">
              <defs>
                <linearGradient id="navGrad" x1="2" y1="2" x2="30" y2="30"><stop stop-color="#4A90D9"/><stop offset="1" stop-color="#5CC9C1"/></linearGradient>
                <path id="navPetal" d="M16 3C17.5 6 20 9 22.5 10C20 11 17.5 11.5 16 13C14.5 11.5 12 11 9.5 10C12 9 14.5 6 16 3Z" fill="url(#navGrad)" opacity="0.7"/>
              </defs>
              <use href="#navPetal"/>
              <use href="#navPetal" transform="rotate(90 16 16)"/>
              <use href="#navPetal" transform="rotate(180 16 16)"/>
              <use href="#navPetal" transform="rotate(270 16 16)"/>
              <circle cx="16" cy="16" r="5.5" fill="url(#navGrad)"/>
            </svg>
            <span>{{ site.name }}</span>
          </a>
          <nav class="nav-links">
            <a v-for="(link, i) in links(s)" :key="i" :href="safeLink(link.href)">{{ link.title }}</a>
          </nav>
          <div class="nav-actions">
            <button v-if="s.primary" class="btn-ghost" @click="emit('login')">{{ s.primary }}</button>
            <button v-if="s.secondary" class="btn-nav-cta" @click="emit('login')">{{ s.secondary }}</button>
          </div>
        </div>
      </header>

      <!-- ════════ Hero ════════ -->
      <section v-else-if="s.type === 'hero'" :id="s.id" class="hero" :style="background">
        <div class="hero-bg">
          <div class="hero-grid"></div>
          <div class="hero-glow hero-glow-1"></div>
          <div class="hero-glow hero-glow-2"></div>
        </div>
        <div class="hero-content container">
          <div v-if="s.tag" class="hero-badge">
            <span class="badge-pulse"></span>
            {{ s.tag }}
          </div>
          <h1 class="hero-title">
            {{ s.title }}<br v-if="s.accent">
            <span class="text-gradient">{{ s.accent }}</span>
          </h1>
          <p class="hero-desc">{{ s.description }}</p>
          <div class="hero-actions">
            <button v-if="s.primary" class="btn-primary" @click="emit('login')">
              {{ s.primary }}
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none"><path d="M5 12H19M19 12L13 6M19 12L13 18" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>
            </button>
            <button v-if="s.secondary" class="btn-outline" @click="emit('login')">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none"><path d="M8 6L14 12L8 18" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"/></svg>
              {{ s.secondary }}
            </button>
          </div>

          <dl v-if="s.items.length" class="hero-highlights">
            <div v-for="(entry, i) in s.items" :key="i">
              <dt>{{ entry.title }}</dt>
              <dd>{{ entry.desc }}</dd>
            </div>
          </dl>
        </div>
      </section>

      <!-- ════════ Features ════════ -->
      <section v-else-if="s.type === 'features'" :id="s.id" class="features">
        <div class="container">
          <div class="section-header scroll-reveal">
            <span v-if="s.tag" class="section-tag">{{ s.tag }}</span>
            <h2 class="section-title">{{ s.title }}</h2>
            <p class="section-desc">{{ s.description }}</p>
          </div>

          <div class="features-grid">
            <div v-for="(f, i) in s.items" :key="i" class="feature-card scroll-reveal" :style="{ transitionDelay: `${i * 0.06}s` }">
              <div class="feature-icon" v-html="featureIcons[i % featureIcons.length]!"></div>
              <h3>{{ f.title }}</h3>
              <p>{{ f.desc }}</p>
            </div>
          </div>
        </div>
      </section>

      <!-- ════════ Workflow ════════ -->
      <section v-else-if="s.type === 'workflow'" :id="s.id" class="workflow">
        <div class="container container-narrow">
          <div class="section-header scroll-reveal">
            <span v-if="s.tag" class="section-tag">{{ s.tag }}</span>
            <h2 class="section-title">{{ s.title }}</h2>
            <p class="section-desc">{{ s.description }}</p>
          </div>

          <div class="steps-list">
            <div v-for="(step, i) in s.items" :key="i" class="step-row scroll-reveal" :style="{ transitionDelay: `${i * 0.08}s` }">
              <div class="step-num">{{ String(i + 1).padStart(2, '0') }}</div>
              <div class="step-divider-v"></div>
              <div class="step-card">
                <h3>{{ step.title }}</h3>
                <p>{{ step.desc }}</p>
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- ════════ Cases ════════ -->
      <section v-else-if="s.type === 'cases'" :id="s.id" class="cases">
        <div class="container">
          <div class="section-header scroll-reveal">
            <span v-if="s.tag" class="section-tag">{{ s.tag }}</span>
            <h2 class="section-title">{{ s.title }}</h2>
            <p class="section-desc">{{ s.description }}</p>
          </div>

          <div class="cases-grid">
            <div v-for="(c, i) in s.items" :key="i" class="case-card scroll-reveal" :style="{ transitionDelay: `${i * 0.06}s` }">
              <div class="case-icon" v-html="caseIcons[i % caseIcons.length]!"></div>
              <h3>{{ c.title }}</h3>
              <p>{{ c.desc }}</p>
            </div>
          </div>
        </div>
      </section>

      <!-- ════════ CTA ════════ -->
      <section v-else-if="s.type === 'cta'" :id="s.id" class="cta">
        <div class="container">
          <div class="cta-card scroll-reveal">
            <div class="cta-bg-orb cta-orb-1"></div>
            <div class="cta-bg-orb cta-orb-2"></div>
            <h2>{{ s.title }}<br v-if="s.accent">{{ s.accent }}</h2>
            <p>{{ s.description }}</p>
            <div class="cta-buttons">
              <button v-if="s.primary" class="btn-cta-primary" @click="emit('login')">{{ s.primary }}</button>
              <button v-if="s.secondary" class="btn-cta-outline" @click="emit('login')">{{ s.secondary }}</button>
            </div>
          </div>
        </div>
      </section>

      <!-- ════════ Footer ════════ -->
      <footer v-else-if="s.type === 'footer'" :id="s.id" class="footer">
        <div class="container">
          <div class="footer-grid">
            <div class="footer-brand">
              <div class="footer-logo-row">
                <img v-if="imageUrl(site.logo)" :src="site.logo" alt="" class="brand-image" />
                <svg v-else width="24" height="24" viewBox="0 0 32 32" fill="none">
                  <defs>
                    <linearGradient id="ftGrad" x1="2" y1="2" x2="30" y2="30"><stop stop-color="#4A90D9"/><stop offset="1" stop-color="#5CC9C1"/></linearGradient>
                    <path id="ftPetal" d="M16 3C17.5 6 20 9 22.5 10C20 11 17.5 11.5 16 13C14.5 11.5 12 11 9.5 10C12 9 14.5 6 16 3Z" fill="url(#ftGrad)" opacity="0.7"/>
                  </defs>
                  <use href="#ftPetal"/>
                  <use href="#ftPetal" transform="rotate(90 16 16)"/>
                  <use href="#ftPetal" transform="rotate(180 16 16)"/>
                  <use href="#ftPetal" transform="rotate(270 16 16)"/>
                  <circle cx="16" cy="16" r="5.5" fill="url(#ftGrad)"/>
                </svg>
                <span>{{ site.name }}</span>
              </div>
              <p>{{ s.description }}</p>
            </div>
            <div v-for="[group, entries] in columns(s)" :key="group" class="footer-col">
              <h4>{{ group }}</h4>
              <a v-for="(link, i) in entries" :key="i" :href="safeLink(link.href)"
                :target="link.newTab ? '_blank' : undefined" rel="noopener noreferrer">{{ link.title }}</a>
            </div>
          </div>
          <div class="footer-bottom">
            <p v-if="site.copyright">{{ site.copyright }}</p>
            <a v-if="site.filing && site.filingUrl" :href="safeLink(site.filingUrl)" target="_blank" rel="noopener noreferrer">{{ site.filing }}</a>
            <span v-else-if="site.filing">{{ site.filing }}</span>
            <a v-for="(link, i) in links(s).filter(entry => entry.bottom)" :key="i" :href="safeLink(link.href)"
              :target="link.newTab ? '_blank' : undefined" rel="noopener noreferrer">{{ link.title }}</a>
          </div>
        </div>
      </footer>
      <section v-else-if="s.type === 'notice'" :id="s.id" class="notice">
        <strong>{{ s.title }}</strong> {{ s.description }}
      </section>
      <section v-else-if="s.type === 'text'" :id="s.id" class="intro container-narrow">
        <h2 class="section-title">{{ s.title }}</h2>
        <img v-if="imageUrl(s.accent)" :src="s.accent" alt="">
        <p>{{ s.description }}</p>
      </section>
    </template>
  </div>
</template>

<style scoped>
.landing { overflow-wrap: anywhere; }
.has-nav { --header-height: 66px; }
.landing > section { scroll-margin-top: var(--header-height, 0); }
.navbar.pinned { position: sticky; }
.brand-image { height: 30px; max-width: 96px; object-fit: contain; }
.nav-brand, .nav-links { min-width: 0; overflow: hidden; }
.nav-brand span, .nav-links a { text-overflow: ellipsis; white-space: nowrap; overflow: hidden; }
.nav-actions { flex-shrink: 0; }
.preview .scroll-reveal { opacity: 1; transform: none; transition: none; }
.preview * { animation: none !important; }
.notice { background: var(--surface-accent); color: var(--brand-primary-dark); padding: 14px 24px; text-align: center; white-space: pre-line; }
.notice strong { margin: 0 12px; }
.footer-bottom a:hover { color: white; text-decoration: underline; }
.intro { padding-block: 64px; text-align: center; }
.intro img { margin: 24px auto; border-radius: 16px; }
.intro p { white-space: pre-line; color: var(--text-secondary); }
/* ════════════ Navbar ════════════ */
.navbar {
  position: relative;
  top: 0;
  left: 0;
  right: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border-bottom: 1px solid var(--border-default);
}

.nav-inner {
  height: 66px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.nav-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-weight: 700;
  font-size: 17px;
  color: var(--text-primary);
  letter-spacing: -0.01em;
}

.nav-links {
  display: flex;
  gap: 36px;
}

.nav-links a {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-secondary);
  transition: color 0.2s ease;
}

.nav-links a:hover {
  color: var(--brand-primary);
}

.nav-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.btn-ghost {
  padding: 7px 18px;
  border-radius: var(--radius-xs);
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-secondary);
  background: transparent;
  transition: all 0.2s ease;
}

.btn-ghost:hover {
  color: var(--brand-primary);
  background: rgba(74, 144, 217, 0.06);
}

.btn-nav-cta {
  padding: 7px 20px;
  border-radius: var(--radius-xs);
  font-size: 13.5px;
  font-weight: 600;
  color: #fff;
  background: var(--brand-primary);
  transition: all 0.2s ease;
}

.btn-nav-cta:hover {
  background: var(--brand-primary-dark);
}

/* ════════════ Hero ════════════ */
.hero {
  position: relative;
  min-height: calc(100vh - var(--header-height, 0px));
  display: flex;
  align-items: center;
  background: linear-gradient(180deg, #f0f6fc 0%, #f8fafc 60%, #ffffff 100%);
  overflow: hidden;
  padding: calc(100px - var(--header-height, 0px)) 0 80px;
}

.hero-bg {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.hero-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(74, 144, 217, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(74, 144, 217, 0.04) 1px, transparent 1px);
  background-size: 56px 56px;
  mask-image: radial-gradient(ellipse 70% 70% at 50% 40%, black 30%, transparent 70%);
}

.hero-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(120px);
}

.hero-glow-1 {
  width: 500px;
  height: 500px;
  background: rgba(74, 144, 217, 0.12);
  top: -100px;
  right: -150px;
}

.hero-glow-2 {
  width: 350px;
  height: 350px;
  background: rgba(92, 201, 193, 0.1);
  bottom: -80px;
  left: -100px;
}

.hero-content {
  text-align: center;
  position: relative;
  z-index: 2;
  max-width: 720px;
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 16px;
  border-radius: 100px;
  background: rgba(74, 144, 217, 0.08);
  border: 1px solid rgba(74, 144, 217, 0.15);
  font-size: 13px;
  font-weight: 500;
  color: var(--brand-primary-dark);
  margin-bottom: 32px;
  animation: fade-in-up 0.5s ease;
}

.badge-pulse {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand-accent);
  animation: pulse-ring 2.5s ease-in-out infinite;
}

.hero-title {
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: clamp(42px, 6vw, 68px);
  font-weight: 800;
  line-height: 1.12;
  letter-spacing: -0.03em;
  color: var(--text-primary);
  margin-bottom: 20px;
  animation: fade-in-up 0.5s ease 0.1s both;
}

.hero-desc {
  font-size: 16px;
  line-height: 1.7;
  color: var(--text-secondary);
  max-width: 560px;
  margin: 0 auto 40px;
  animation: fade-in-up 0.5s ease 0.2s both;
}

.hero-actions {
  display: flex;
  gap: 14px;
  justify-content: center;
  animation: fade-in-up 0.5s ease 0.3s both;
}

.btn-primary {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 14px 32px;
  border-radius: var(--radius-sm);
  background: var(--brand-primary);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  transition: all 0.2s ease;
  box-shadow: 0 4px 16px rgba(74, 144, 217, 0.3);
  letter-spacing: 0.01em;
}

.btn-primary:hover {
  background: var(--brand-primary-light);
  box-shadow: 0 6px 24px rgba(74, 144, 217, 0.4);
  transform: translateY(-1px);
}

.btn-outline {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 14px 32px;
  border-radius: var(--radius-sm);
  border: 1.5px solid var(--border-default);
  color: var(--text-secondary);
  font-size: 15px;
  font-weight: 600;
  background: transparent;
  transition: all 0.2s ease;
  letter-spacing: 0.01em;
}

.btn-outline:hover {
  border-color: var(--brand-primary);
  color: var(--brand-primary);
  background: rgba(74, 144, 217, 0.04);
}

/* Hero highlights */
.hero-highlights {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  max-width: 560px;
  margin: 80px auto 0;
  animation: fade-in-up 0.5s ease 0.4s both;
}

.hero-highlights > div + div {
  border-left: 1px solid var(--border-default);
}

.hero-highlights dt {
  font-size: 24px;
  font-weight: 700;
  color: var(--text-primary);
  line-height: 1.25;
}

.hero-highlights dd {
  margin: 8px 0 0;
  font-size: 13px;
  color: var(--brand-accent-dark);
  font-weight: 500;
}

/* ════════════ Section Headers ════════════ */
.section-header {
  text-align: center;
  margin-bottom: 64px;
}

.section-tag {
  display: inline-block;
  padding: 4px 14px;
  border-radius: 100px;
  background: rgba(74, 144, 217, 0.08);
  color: var(--brand-primary-dark);
  font-size: 12.5px;
  font-weight: 600;
  letter-spacing: 0.03em;
  margin-bottom: 16px;
}

.section-title {
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: clamp(26px, 3.5vw, 38px);
  font-weight: 800;
  color: var(--text-primary);
  letter-spacing: -0.02em;
  margin-bottom: 12px;
}

.section-desc {
  font-size: 15px;
  color: var(--text-secondary);
  max-width: 440px;
  margin: 0 auto;
}

/* ════════════ Features ════════════ */
.features {
  padding: 120px 0;
  background: var(--surface-white);
}

.features-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 20px;
}

.feature-card {
  padding: 36px 30px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-white);
  transition: all var(--ease-in-out);
  cursor: pointer;
}

.feature-card:hover {
  border-color: rgba(74, 144, 217, 0.15);
  box-shadow: var(--shadow-lg);
  transform: translateY(-2px);
}

.feature-icon {
  width: 42px;
  height: 42px;
  border-radius: 10px;
  background: var(--surface-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--brand-primary);
  margin-bottom: 20px;
  transition: all var(--ease-in-out);
}

.feature-card:hover .feature-icon {
  background: var(--brand-primary);
  color: #fff;
}

.feature-card h3 {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 8px;
}

.feature-card p {
  font-size: 13.5px;
  color: var(--text-secondary);
  line-height: 1.65;
  margin: 0;
}

/* ════════════ Workflow ════════════ */
.workflow {
  padding: 120px 0;
  background: var(--surface-subtle);
}

.steps-list {
  display: flex;
  flex-direction: column;
  gap: 0;
}

.step-row {
  display: flex;
  gap: 28px;
  align-items: stretch;
}

.step-num {
  width: 52px;
  height: 52px;
  border-radius: 14px;
  background: linear-gradient(135deg, rgba(74, 144, 217, 0.1), rgba(92, 201, 193, 0.08));
  display: flex;
  align-items: center;
  justify-content: center;
  font-family: 'Poppins', sans-serif;
  font-size: 20px;
  font-weight: 800;
  color: var(--brand-primary);
  flex-shrink: 0;
}

.step-divider-v {
  width: 2px;
  background: linear-gradient(to bottom, var(--brand-primary), var(--brand-accent));
  border-radius: 1px;
  flex-shrink: 0;
  opacity: 0.2;
  margin: 4px 0;
}

.step-row:last-child .step-divider-v {
  opacity: 0;
}

.step-card {
  flex: 1;
  padding: 18px 0 36px;
}

.step-card h3 {
  font-size: 18px;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 6px;
}

.step-card p {
  font-size: 14px;
  color: var(--text-secondary);
  line-height: 1.6;
  margin: 0;
}

/* ════════════ Cases ════════════ */
.cases {
  padding: 120px 0;
  background: var(--surface-white);
}

.cases-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 20px;
}

.case-card {
  padding: 32px 20px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--surface-white);
  text-align: center;
  transition: all var(--ease-in-out);
  cursor: pointer;
}

.case-card:hover {
  border-color: rgba(74, 144, 217, 0.15);
  box-shadow: var(--shadow-md);
  transform: translateY(-2px);
}

.case-icon {
  width: 52px;
  height: 52px;
  border-radius: 12px;
  background: var(--surface-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--brand-primary);
  margin: 0 auto 14px;
  transition: all var(--ease-in-out);
}

.case-card:hover .case-icon {
  background: var(--brand-primary);
  color: #fff;
}

.case-card h3 {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 6px;
}

.case-card p {
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
  margin: 0;
}

/* ════════════ CTA ════════════ */
.cta {
  padding: 100px 0;
  background: var(--surface-subtle);
}

.cta-card {
  position: relative;
  text-align: center;
  padding: 80px 48px;
  border-radius: var(--radius-xl);
  background: linear-gradient(135deg, var(--brand-primary), var(--brand-primary-dark), #2a6cb6);
  overflow: hidden;
}

.cta-bg-orb {
  position: absolute;
  border-radius: 50%;
  filter: blur(80px);
  pointer-events: none;
}

.cta-orb-1 {
  width: 280px;
  height: 280px;
  background: rgba(92, 201, 193, 0.2);
  top: -100px;
  right: -60px;
}

.cta-orb-2 {
  width: 200px;
  height: 200px;
  background: rgba(255, 255, 255, 0.1);
  bottom: -80px;
  left: -40px;
}

.cta-card h2 {
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-size: clamp(26px, 3.5vw, 38px);
  font-weight: 800;
  color: #fff;
  position: relative;
  z-index: 1;
  margin-bottom: 16px;
  letter-spacing: -0.02em;
}

.cta-card p {
  font-size: 15px;
  color: rgba(255, 255, 255, 0.75);
  position: relative;
  z-index: 1;
  margin-bottom: 36px;
}

.cta-buttons {
  display: flex;
  gap: 14px;
  justify-content: center;
  position: relative;
  z-index: 1;
}

.btn-cta-primary {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 14px 32px;
  border-radius: var(--radius-sm);
  background: #fff;
  color: var(--brand-primary-dark);
  font-size: 15px;
  font-weight: 600;
  transition: all 0.2s ease;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
}
.btn-cta-primary:hover {
  transform: translateY(-1px);
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.18);
}

.btn-cta-outline {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 14px 32px;
  border-radius: var(--radius-sm);
  border: 1.5px solid rgba(255, 255, 255, 0.4);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  background: transparent;
  transition: all 0.2s ease;
}
.btn-cta-outline:hover {
  background: rgba(255, 255, 255, 0.1);
  border-color: rgba(255, 255, 255, 0.7);
}

/* ════════════ Footer ════════════ */
.footer {
  --text-on-dark-muted: #b7c4d8;
  background: var(--surface-footer);
  padding: 72px 0 32px;
}

.footer-grid {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr 1fr;
  gap: 48px;
  margin-bottom: 48px;
}

.footer-logo-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-family: 'Poppins', 'Noto Sans SC', sans-serif;
  font-weight: 700;
  font-size: 16px;
  color: var(--text-on-dark);
  margin-bottom: 10px;
}

.footer-brand p {
  font-size: 13.5px;
  color: var(--text-on-dark-muted);
  line-height: 1.7;
  margin: 0;
}

.footer-col h4 {
  font-size: 12px;
  font-weight: 700;
  color: var(--text-on-dark);
  text-transform: uppercase;
  letter-spacing: 0.05em;
  margin-bottom: 16px;
}

.footer-col a {
  display: block;
  font-size: 13.5px;
  color: var(--text-on-dark-muted);
  padding: 3px 0;
  transition: color 0.2s ease;
}

.footer-col a:hover {
  color: var(--text-on-dark);
}

.footer-bottom {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  justify-content: center;
  color: #b7c4d8;
  font-size: 13px;
  padding-top: 28px;
  border-top: 1px solid var(--border-on-dark);
  text-align: center;
}

.footer-bottom p {
  font-size: 13px;
  color: inherit;
  margin: 0;
}

/* ════════════ Responsive ════════════ */
@media (max-width: 1024px) {
  .features-grid { grid-template-columns: repeat(2, 1fr); }
  .cases-grid { grid-template-columns: repeat(2, 1fr); }
  .footer-grid { grid-template-columns: 1fr 1fr; }
}

@media (max-width: 768px) {
  .nav-links { display: none; }
  .hero { padding: calc(140px - var(--header-height, 0px)) 0 60px; }
  .hero-title { font-size: 36px; }
  .hero-actions { flex-direction: column; align-items: center; }
  .hero-highlights { margin-top: 48px; }
  .hero-highlights dt { font-size: clamp(18px, 5vw, 22px); }
  .hero-highlights dd { font-size: clamp(11px, 3vw, 13px); }
  .features-grid { grid-template-columns: 1fr; }
  .cases-grid { grid-template-columns: 1fr 1fr; }
  .cta-card { padding: 48px 24px; }
  .cta-buttons { flex-direction: column; align-items: center; }
  .footer-grid { grid-template-columns: 1fr; gap: 32px; }
}
</style>
