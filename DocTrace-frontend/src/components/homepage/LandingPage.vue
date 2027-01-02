<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { safeLink, imageUrl, type Homepage, type Section, type Item } from '@/types/homepage'

const props = defineProps<{ page: Homepage; preview: boolean }>()
const emit = defineEmits<{ login: [mode?: 'login' | 'register'] }>()
const root = ref<HTMLElement>()
const menuOpen = ref(false)
const builtIn = computed(() => props.page.mode === 'DEFAULT')

// 已发布的可视化模板只有按钮文案，没有单独的动作字段。
function openAction(label: string) {
  switch (label.trim()) {
    case '免费试用':
    case '免费注册':
    case '注册':
      emit('login', 'register')
      break
    default:
      emit('login')
  }
}

const site = computed(() => props.page.site)
// 兼容已发布的旧模板，不改动管理员保存的配置和其他自定义按钮。
const sections = computed(() => props.page.sections.filter(s => s.enabled).map(section =>
  section.secondary?.trim() === '查看演示' ? { ...section, secondary: '' } : section
))
const theme = computed(() => {
  const color = site.value.primary
  if (builtIn.value || color === '#5258d9') return { '--brand-primary': '#5048ee' }
  return {
    '--blue': color,
    '--brand-fill': color,
    '--brand-primary': color,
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
  return section.items.filter(({ href }) => {
    if (!href || safeLink(href) === '#') return false
    return !href.startsWith('#') || sections.value.some(s => '#' + s.id === href)
  })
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
  if (props.preview) return
  // 直接访问带锚点的首页时，模块在异步加载配置后才挂载。
  const id = location.hash.slice(1)
  if (id && sections.value.some(section => section.id === id)) {
    document.getElementById(id)?.scrollIntoView()
  }
  if (!window.IntersectionObserver) {
    root.value?.querySelectorAll('.scroll-reveal').forEach(el => el.classList.add('is-visible'))
    return
  }
  observer = new IntersectionObserver(entries => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue
      entry.target.classList.add('is-visible')
      observer?.unobserve(entry.target)
    }
  }, { rootMargin: '0px 0px 80px' })
  root.value?.querySelectorAll('.scroll-reveal').forEach(el => observer?.observe(el))
})
onUnmounted(() => observer?.disconnect())

const icons = {
  documents: 'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z M14 2v6h6M8 12h8m-8 4h5',
  search: 'M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0ZM16 16l5 5M8 10.5h5m-2.5-2.5v5',
  source: 'M9 12l2 2 4-5M12 2c3 2 6 3 9 3 0 10-2 14-9 17C5 19 3 15 3 5c3 0 6-1 9-3Z',
  stack: 'M2 7l10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5',
  spark: 'M10 3q1 8 9 9-8 1-9 9-1-8-9-9 8-1 9-9ZM19 2v6m-3-3h6',
  team: 'M11 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM1 20v-1a5 5 0 0 1 5-5h2a5 5 0 0 1 5 5v1M15 4a4 4 0 0 1 0 8m1 2a6 6 0 0 1 6 6',
  quote: 'M10 5H3v8h4q0 3-4 5l2 2q5-2 5-8ZM21 5h-7v8h4q0 3-4 5l2 2q5-2 5-8Z',
}
const highlightIcons = new Map([
  ['多格式解析', icons.documents], ['图文解析', icons.documents],
  ['混合检索', icons.search], ['智能体', icons.spark], ['答案溯源', icons.source],
])
const features = [icons.stack, icons.search, icons.spark, icons.team, icons.quote, icons.source]
const cases = [
  'M14 2 4 14h7l-1 8 10-12h-7Z',
  'M2 9l10-6 10 6ZM5 12v6m7-6v6m7-6v6M2 21h20',
  'M2 8l10-5 10 5-10 5ZM6 11v6q6 5 12 0v-6M22 8v8',
  'M3 21V4h4l1 9 6-5v5l7-5v13ZM7 17h1m3 0h1m3 0h1',
]
</script>

<template>
  <div ref="root" class="landing" @click="menuOpen = false" :class="{ preview, 'has-nav': sections[0]?.type === 'nav' }" :style="theme">
    <template v-for="s in sections" :key="s.id">
      <!-- ════════ Navbar ════════ -->
      <header v-if="s.type === 'nav'" :id="s.id" :class="['navbar', { pinned: sections[0] === s }]">
        <div class="nav-inner container" @keydown.esc="menuOpen = false">
          <a href="/" class="nav-brand">
            <img v-if="imageUrl(site.logo)" :src="site.logo" alt="" class="brand-image" />
            <img v-else src="/doctrace.svg" alt="" width="36" height="36" />
            <span>{{ site.name }}</span>
          </a>
          <nav class="nav-links" :class="{ expanded: menuOpen }" aria-label="首页导航">
            <a v-for="(link, i) in links(s)" :key="i" :href="safeLink(link.href)">{{ link.title }}</a>
          </nav>
          <div class="nav-actions">
            <button v-if="s.primary" class="btn-ghost" @click="openAction(s.primary)">{{ s.primary }}</button>
            <button v-if="s.secondary" class="btn-nav-cta" @click="openAction(builtIn ? '免费注册' : s.secondary)">
              {{ builtIn ? '免费注册' : s.secondary }}
            </button>
            <button v-if="links(s).length" class="menu-toggle" :aria-expanded="menuOpen" aria-label="切换导航" @click.stop="menuOpen = !menuOpen">
              <svg class="icon" viewBox="0 0 24 24"><path :d="menuOpen ? 'M5 5l14 14M5 19 19 5' : 'M3 6h18M3 12h18M3 18h18'" /></svg>
            </button>
          </div>
        </div>
      </header>

      <!-- ════════ Hero ════════ -->
      <section v-else-if="s.type === 'hero'" :id="s.id" class="hero" :style="background">
        <div class="hero-content container" :class="{ centered: !!site.background }">
          <div class="hero-copy">
            <div v-if="s.tag" class="hero-badge">
              <svg class="icon" viewBox="0 0 24 24"><path :d="icons.spark" /></svg>
              {{ s.tag }}
            </div>
            <h1 class="hero-title">
              {{ s.title }}<br v-if="s.accent">
              <span v-if="s.accent" class="text-gradient">{{ s.accent }}</span>
            </h1>
            <p v-if="s.description" class="hero-desc">{{ s.description }}</p>
            <div v-if="s.primary || s.secondary" class="hero-actions">
              <button v-if="s.primary" class="btn-primary" @click="openAction(s.primary)">
                {{ s.primary }}
                <svg class="icon" viewBox="0 0 24 24"><path d="M4 12h16m-7-7 7 7-7 7" /></svg>
              </button>
              <button v-if="s.secondary" class="btn-outline" @click="openAction(s.secondary)">
                <svg v-if="s.secondary === '进入工作台'" class="icon" viewBox="0 0 24 24">
                  <path d="M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z" />
                </svg>
                {{ s.secondary }}
              </button>
            </div>
          </div>
          <img v-if="!site.background" class="hero-art" src="@/assets/knowledge.svg" alt="" width="660" height="530" />
          <dl v-if="s.items.length" class="hero-highlights">
            <div v-for="(entry, i) in s.items" :key="i">
              <dt>
                <span class="highlight-icon">
                  <svg class="icon" viewBox="0 0 24 24"><path :d="highlightIcons.get(entry.title) ?? icons.stack" /></svg>
                </span>
                {{ entry.title }}
              </dt>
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
            <div v-for="(f, i) in s.items" :key="i" class="feature-card scroll-reveal" :style="{ '--delay': `${(i % 3) * 60}ms` }">
              <div class="feature-icon">
                <svg class="icon" viewBox="0 0 24 24"><path :d="features[i % features.length]" /></svg>
              </div>
              <h3>{{ f.title }}</h3>
              <p>{{ f.desc }}</p>
            </div>
          </div>
        </div>
      </section>

      <!-- ════════ Workflow ════════ -->
      <section v-else-if="s.type === 'workflow'" :id="s.id" class="workflow">
        <div class="container">
          <div class="section-header scroll-reveal">
            <span v-if="s.tag" class="section-tag">{{ s.tag }}</span>
            <h2 class="section-title">{{ s.title }}</h2>
            <p class="section-desc">{{ s.description }}</p>
          </div>

          <div class="steps-list">
            <div v-for="(step, i) in s.items" :key="i" class="step-row scroll-reveal" :style="{ '--delay': `${(i % 4) * 60}ms` }">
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
            <div v-for="(c, i) in s.items" :key="i" class="case-card scroll-reveal" :style="{ '--delay': `${(i % 3) * 60}ms` }">
              <div class="case-icon">
                <svg class="icon" viewBox="0 0 24 24"><path :d="cases[i % cases.length]" /></svg>
              </div>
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
            <div v-if="s.primary || s.secondary" class="cta-buttons">
              <button v-if="s.primary" class="btn-cta-primary" @click="openAction(s.primary)">{{ s.primary }}</button>
              <button v-if="s.secondary" class="btn-cta-outline" @click="openAction(s.secondary)">{{ s.secondary }}</button>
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
                <img v-else src="/doctrace.svg" alt="" width="36" height="36" />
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
.landing {
  --ink: #111f40;
  --muted: #536480;
  --line: #dfe7f6;
  --blue: #2769f6;
  --brand-fill: var(--brand-gradient);
  overflow-wrap: anywhere;
  color: var(--ink);
}
.landing.has-nav { --header-height: 76px; }
.landing > section { scroll-margin-top: var(--header-height, 0); }
.container { max-width: 1248px; padding-inline: 40px; }
.icon {
  display: inline-block;
  width: 24px;
  height: 24px;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.75;
  stroke-linejoin: round;
  stroke-linecap: round;
  flex: none;
}
.landing button { transition: color .2s, background-color .2s, transform .2s, box-shadow .2s, border-color .2s; }
.landing button:active { transform: scale(.97); }
.brand-image { height: 34px; max-width: 96px; object-fit: contain; }
.scroll-reveal { transition-delay: var(--delay, 0s); }
.preview .scroll-reveal { opacity: 1; transform: none; transition: none; }
.preview * { animation: none !important; }
.notice { background: var(--surface-accent); color: var(--brand-primary-dark); padding: 14px 24px; text-align: center; white-space: pre-line; }
.notice strong { margin: 0 12px; }
.intro { padding-block: 64px; text-align: center; }
.intro img { margin: 24px auto; border-radius: 16px; }
.intro p { white-space: pre-line; color: var(--muted); }

/* Navigation */
.navbar {
  position: relative;
  top: 0;
  z-index: 100;
  background: rgb(255 255 255 / 88%);
  backdrop-filter: blur(20px);
  border-bottom: 1px solid #e8edfa;
}
.navbar.pinned { position: sticky; }
.nav-inner, .nav-brand, .nav-links, .nav-actions, .footer-logo-row {
  display: flex;
  align-items: center;
}
.nav-inner { min-height: calc(var(--header-height, 76px) - 1px); justify-content: space-between; gap: 24px; }
.nav-brand, .footer-logo-row {
  gap: 10px;
  font: 700 23px/1.2 'Poppins', system-ui, sans-serif;
  letter-spacing: -.8px;
  min-width: 0;
}
.nav-brand img { flex: none; }
.nav-brand span, .nav-links a { text-overflow: ellipsis; white-space: nowrap; overflow: hidden; }
.nav-links { gap: clamp(24px, 3.2vw, 50px); min-width: 0; color: #34435f; font-size: 15px; font-weight: 500; }
.nav-links a { position: relative; padding-block: 10px; transition: color .2s; }
.nav-links a::after {
  content: '';
  position: absolute;
  height: 2px;
  inset: auto 0 2px;
  transform: scaleX(0);
  transition: transform .24s;
  background: currentColor;
}
.nav-links a:hover, .btn-ghost:hover { color: var(--blue); }
.nav-links a:hover::after { transform: scaleX(1); }
.nav-actions { gap: 12px; max-width: 50%; }
.nav-actions button { padding: 10px 20px; font-size: 14px; font-weight: 600; border-radius: 10px; }
.btn-ghost, .menu-toggle { background: transparent; color: inherit; }
.nav-actions .menu-toggle { display: none; padding: 5px; }
.btn-nav-cta, .btn-primary {
  color: white;
  background: var(--brand-fill);
  box-shadow: inset 0 1px 0 #ffffff55, 0 4px 12px #2b58eb26;
}
.btn-nav-cta:hover, .btn-primary:hover { transform: translateY(-2px); box-shadow: 0 9px 24px #365efa40; }

/* Front page */
.hero {
  position: relative;
  overflow: hidden;
  background:
    radial-gradient(ellipse 49% 75% at 77% 45%, #cbdfff99, transparent 76%),
    radial-gradient(ellipse 42% 60% at 95% 75%, #e3dcff90, transparent 80%),
    linear-gradient(115deg, #fcfdff, #f1f7ff 57%, #f6f7ff);
}
.hero::before {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(#5788e047 .85px, transparent 1.2px) 0 0 / 23px 23px;
  mask-image: radial-gradient(ellipse 50% 70% at 77% 42%, #000, transparent);
  pointer-events: none;
}
.hero-content {
  position: relative;
  display: grid;
  grid-template-columns: 45% 55%;
  align-items: center;
  padding-block: clamp(48px, 6vh, 84px) clamp(38px, 5.6vh, 66px);
  row-gap: clamp(24px, 4vh, 56px);
}
.hero-copy { position: relative; z-index: 1; padding-block: 20px; }
.hero-art {
  justify-self: center;
  max-width: none;
  width: 110%;
  height: auto;
  user-select: none;
  pointer-events: none;
  animation: focus-in .75s both;
}
.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 14px;
  border-radius: 40px;
  background: #ffffffb8;
  border: 1px solid #d9e4ff;
  font-size: 14px;
  font-weight: 600;
  color: var(--blue);
  box-shadow: 0 3px 8px #3974f309;
}
.hero-badge .icon { width: 18px; height: 18px; }
.hero-title {
  font-size: clamp(48px, 5.1vw, 74px);
  font-weight: 800;
  line-height: 1.18;
  letter-spacing: -.035em;
  margin-block: 22px;
  animation: focus-in .54s both;
}
.text-gradient {
  display: inline-block;
  background-image: linear-gradient(108deg, var(--blue) 15%, var(--brand-primary) 95%);
  animation: focus-in .58s .09s both;
}
@keyframes focus-in {
  from { opacity: 0; filter: blur(6px); transform: translateY(10px); }
  to { opacity: 1; filter: none; transform: none; }
}
.hero-desc {
  font-size: clamp(16px, 1.25vw, 18px);
  line-height: 1.9;
  color: var(--muted);
  max-width: 28em;
  text-wrap: balance;
}
.hero-actions, .cta-buttons {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  margin-top: 34px;
}
.hero-actions button, .cta-buttons button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 0 28px;
  min-height: 52px;
  border-radius: 12px;
  font-size: 16px;
  font-weight: 600;
}
.hero-actions .icon { width: 20px; height: 20px; transition: transform .22s; }
.btn-primary { box-shadow: 0 8px 20px #3360f532, inset 0 1px 0 #ffffff55; }
.btn-primary:hover .icon { transform: translateX(4px); }
.btn-outline {
  color: #243655;
  background: #ffffffcc;
  border: 1px solid #d3deef;
  box-shadow: 0 3px 6px #1e439709;
}
.btn-outline:hover { color: var(--blue); border-color: currentColor; transform: translateY(-2px); }
.centered { grid-template-columns: 1fr; }
.centered .hero-copy { max-width: 760px; margin-inline: auto; text-align: center; }
.centered .hero-desc { margin-inline: auto; }
.centered .hero-actions { justify-content: center; }
.hero-highlights {
  grid-column: 1 / -1;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 26px 0;
  padding: 30px 0;
  border-radius: 20px;
  background: #ffffffde;
  border: 1px solid white;
  box-shadow: 0 10px 42px #2949ad0c, 0 2px 8px #2958ad05;
}
.hero-highlights > div {
  --tone: var(--blue);
  width: 100%;
  padding-inline: 12px;
  display: grid;
  align-content: center;
  justify-content: center;
  position: relative;
}
.hero-highlights > div:nth-child(3n+2) { --tone: #7455ee; }
.hero-highlights > div:nth-child(3n+3) { --tone: #049b90; }
.hero-highlights > div:not(:nth-child(3n+1)) { border-left: 1px solid var(--line); }
.hero-highlights dt { position: relative; font-size: 18px; font-weight: 700; }
.hero-highlights dt, .hero-highlights dd { padding-left: 72px; }
.highlight-icon, .feature-icon, .case-icon {
  width: 52px;
  height: 52px;
  border-radius: 16px;
  display: grid;
  place-items: center;
  color: var(--tone, var(--blue));
  background: color-mix(in srgb, currentColor 9%, white);
  transition: transform .3s;
}
.highlight-icon { position: absolute; top: 3px; left: 0; }
.highlight-icon .icon { width: 28px; height: 28px; }
.hero-highlights dd { margin-top: 4px; font-size: 14px; color: var(--muted); }
.hero-highlights > div:hover .highlight-icon { transform: translateY(-3px) rotate(-5deg); }

/* Details */
.features, .workflow, .cases { padding-block: clamp(68px, 7vw, 106px); }
.section-header { text-align: center; margin-bottom: 44px; }
.section-tag {
  display: inline-flex;
  align-items: center;
  gap: 12px;
  color: var(--blue);
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 14px;
}
.section-tag::before, .section-tag::after {
  content: '';
  width: 26px;
  height: 1px;
  background: currentColor;
  opacity: .4;
}
.section-title, .cta-card h2 {
  font-size: clamp(26px, 3vw, 38px);
  margin-bottom: 14px;
  letter-spacing: -.03em;
}
.section-desc { font-size: 16px; color: var(--muted); }
.features-grid, .cases-grid, .steps-list {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 20px;
}
.features-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.feature-card, .case-card {
  border: 1px solid var(--line);
  border-radius: 18px;
  padding: 32px;
  background: linear-gradient(140deg, #f5f8ff, white 63%);
}
.feature-card.is-visible, .case-card.is-visible {
  transition: opacity .5s var(--delay), transform .5s, box-shadow .24s, border-color .24s;
}
.feature-card:hover, .case-card:hover { box-shadow: 0 10px 32px #314ca010; border-color: #cdd9ff; }
.feature-card:hover .feature-icon, .case-card:hover .case-icon { transform: scale(1.09) rotate(-6deg); }
.feature-icon, .case-icon { margin-bottom: 20px; }
.feature-card:nth-child(3n+2) { --tone: #7455ee; }
.feature-card:nth-child(3n+3) { --tone: #049b90; }
.landing h3 { margin-bottom: 10px; font-size: 18px; }
.landing h3 + p { font-size: 14px; color: var(--muted); line-height: 1.85; }
.workflow { background: #f5f8ff; }
.step-row { position: relative; }
.step-num { color: var(--blue); font: 600 36px/1.4 'Poppins', system-ui, sans-serif; margin-bottom: 20px; }
.step-divider-v {
  position: absolute;
  inset: 25px 0 auto 65px;
  height: 2px;
  background: linear-gradient(90deg, #b9d2ff, #dae6ff);
}
.step-row:last-child .step-divider-v { display: none; }
.step-card { padding-right: 14px; }
.case-card { text-align: center; background: white; }
.case-icon { margin-inline: auto; }

/* Call to action and footer */
.cta { padding-bottom: 64px; }
.cta-card {
  position: relative;
  text-align: center;
  padding: 68px 32px;
  border-radius: 26px;
  background: var(--brand-fill);
  overflow: hidden;
  color: white;
  isolation: isolate;
}
.cta-bg-orb {
  position: absolute;
  z-index: -1;
  width: 56%;
  aspect-ratio: 1;
  border-radius: 46%;
  border: 1px solid #ffffff36;
  box-shadow: 0 0 0 30px #ffffff0c, 0 0 0 64px #ffffff0c, 0 0 0 100px #ffffff0c;
  transform: rotate(35deg);
}
.cta-orb-1 { top: -148%; right: -25%; }
.cta-orb-2 { bottom: -145%; left: -26%; }
.cta-card p { color: #ffffffe3; }
.cta-buttons { justify-content: center; }
.btn-cta-primary { background: white; color: var(--brand-primary-dark); }
.btn-cta-outline { color: white; border: 1px solid #ffffff80; background: transparent; }
.cta-buttons button:hover { transform: translateY(-2px); box-shadow: 0 6px 12px #111f4017; }
.footer { background: #f7f9fe; padding: 46px 0 30px; }
.footer-grid { display: flex; gap: 32px 72px; flex-wrap: wrap; }
.footer-brand { margin-right: auto; }
.footer-logo-row { font-size: 20px; margin-bottom: 12px; }
.footer-brand p, .footer-col a, .footer-bottom { color: var(--muted); font-size: 14px; }
.footer-brand + .footer-col:last-child { display: flex; flex-wrap: wrap; align-items: center; gap: 24px; }
.footer-brand + .footer-col:last-child h4 { margin: 0; }
.footer-col h4 { margin-bottom: 10px; }
.footer-col a { display: block; padding: 3px 0; }
.footer a:hover { color: var(--blue); }
.footer-bottom {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 28px;
  padding-top: 24px;
  border-top: 1px solid var(--line);
  margin-top: 28px;
}
.footer-bottom p { margin-right: auto; }

@media (min-width: 1081px) and (max-height: 880px) {
  .hero-content {
    padding-block: clamp(18px, 20vh - 125px, 50px);
    row-gap: clamp(12px, 12vh - 75px, 32px);
  }
  .hero-art { margin-block: clamp(-44px, 25vh - 220px, 0px); }
  .hero-highlights { padding-block: clamp(20px, 7vh - 30px, 30px); }
}
@media (max-width: 1080px) {
  .hero-highlights dt, .hero-highlights dd { padding-left: 56px; }
  .highlight-icon { width: 44px; height: 44px; border-radius: 13px; }
  .hero-highlights dd { font-size: 13px; }
  .feature-card, .case-card { padding: 24px; }
  .steps-list, .cases-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 900px) {
  .container { padding-inline: 26px; }
  .nav-inner { gap: 16px; }
  .nav-actions { gap: 6px; }
  .nav-actions button { padding: 9px 14px; }
  .hero-content { grid-template-columns: 47% 53%; }
  .hero-content.centered { grid-template-columns: minmax(0, 1fr); }
  .hero-art { width: 100%; }
  .hero-title { font-size: 5.55vw; }
  .hero-actions { gap: 12px; }
  .hero-actions button { padding-inline: 18px; font-size: 15px; }
  .hero-highlights > div { text-align: center; }
  .hero-highlights dt, .hero-highlights dd { padding: 0; }
  .highlight-icon { position: static; margin: 0 auto 10px; }
  .features-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 760px) {
  .landing.has-nav { --header-height: 64px; }
  .container { padding-inline: 20px; }
  .nav-inner { gap: 8px; }
  .nav-brand { gap: 6px; font-size: 19px; }
  .nav-brand img { height: 30px; width: 30px; }
  .nav-brand .brand-image { width: auto; }
  .nav-actions { gap: 4px; max-width: 56%; }
  .nav-actions button { padding: 8px 11px; font-size: 13px; border-radius: 8px; }
  .nav-actions .menu-toggle { display: grid; }
  .nav-links {
    display: none;
    position: absolute;
    inset: 100% 0 auto;
    background: white;
    border-top: 1px solid var(--line);
    box-shadow: 0 20px 24px #263b6b13;
    padding: 10px 24px;
    max-height: 60dvh;
    overflow: auto;
  }
  .nav-links.expanded { display: grid; grid-template-columns: minmax(0, 1fr); gap: 4px; }
  .hero-content { grid-template-columns: minmax(0, 1fr); padding-block: 46px 28px; row-gap: 12px; }
  .hero-copy { text-align: center; padding: 0; }
  .hero-badge { font-size: 13px; }
  .hero-title { font-size: clamp(38px, 11vw, 54px); margin-block: 18px; }
  .hero-desc { margin-inline: auto; font-size: 15px; line-height: 1.8; text-wrap: balance; }
  .hero-actions { margin-top: 24px; justify-content: center; }
  .hero-actions button, .cta-buttons button { min-height: 46px; border-radius: 10px; padding-inline: 18px; }
  .hero-art { width: min(108%, 460px); }
  .hero-highlights { padding: 22px 0; }
  .hero-highlights dt { font-size: 15px; }
  .hero-highlights dd { font-size: 12px; text-wrap: balance; }
  .section-desc { font-size: 14px; }
  .section-header { margin-bottom: 28px; }
  .cta-card { padding: 44px 18px; }
  .cta-buttons { gap: 10px; }
  .footer-brand, .footer-bottom p { width: 100%; }
}
@media (max-width: 560px) {
  .features-grid, .steps-list { grid-template-columns: minmax(0, 1fr); }
  .step-row { padding-left: 60px; }
  .step-num { font-size: 28px; position: absolute; left: 0; top: -8px; }
  .step-divider-v { inset: 38px auto 0 16px; width: 2px; height: auto; }
  .case-card { padding: 22px 14px; }
  .case-card p { text-wrap: balance; }
  .cases-grid { gap: 12px; }
}
@media (max-width: 380px) {
  .container { padding-inline: 14px; }
  .nav-brand { font-size: 17px; }
  .nav-actions button { padding-inline: 8px; }
  .hero-actions button, .cta-buttons button { padding-inline: 12px; gap: 6px; font-size: 14px; }
  .hero-highlights > div { padding-inline: 5px; }
}
</style>
