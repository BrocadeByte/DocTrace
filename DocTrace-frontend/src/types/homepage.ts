export const modes = { DEFAULT: '默认首页', VISUAL: '可视化编辑', HTML: '自定义 HTML', EXTERNAL: '外部网页' }
export const labels = {
  nav: '导航栏', hero: '首页主视觉', features: '核心功能', workflow: '工作流程',
  cases: '应用场景', cta: '行动按钮', footer: '页脚', notice: '公告横幅', text: '图文介绍',
}
export type SectionType = keyof typeof labels
export type Mode = keyof typeof modes
export interface Item {
  title: string
  desc: string
  href: string
  group: string
  bottom: boolean
  newTab: boolean
}
export interface Section {
  id: string
  type: SectionType
  enabled: boolean
  tag: string
  title: string
  accent: string
  description: string
  primary: string
  secondary: string
  items: Item[]
}
export interface Homepage {
  mode: Mode
  site: {
    name: string; title: string; description: string; logo: string; favicon: string
    primary: string; background: string; copyright: string; filing: string; filingUrl: string
  }
  sections: Section[]
  html: string
  css: string
  url: string
  showLogin: boolean
}

export function item(title = '', desc = '', href = '', group = ''): Item {
  return { title, desc, href, group, bottom: false, newTab: false }
}

export function section(type: SectionType): Section {
  const links = [item('核心功能', '', '#features'), item('工作流程', '', '#workflow'), item('应用场景', '', '#cases')]
  const presets: Record<SectionType, Partial<Section>> = {
    nav: { primary: '登录', secondary: '免费试用', items: links },
    hero: {
      tag: '企业级 AI 知识平台', title: '让每一次提问', accent: '都有据可查',
      description: '把团队文档汇集到知识库，用自然语言提问。AI 帮你找到答案，点击引用就能核对原文。',
      primary: '开始使用', secondary: '进入工作台',
      items: [item('多格式解析', '提取文档中的文字、表格和图片'), item('混合检索', '结合关键词和语义查找相关段落'), item('答案溯源', '从回答中的引用回到文档原文')],
    },
    features: {
      tag: '核心功能', title: '从整理文档到找到答案', description: '在同一个工作台管理资料、协作提问、核对来源。',
      items: [
        item('文档知识管理', '上传多种格式文档，自动切片、向量化、索引入库，支持断点续传。'),
        item('知识库问答', '用自己的话提问，AI 从小组文档中检索相关段落，结合上下文回答。'),
        item('AI 智能助手', '围绕同一个问题连续追问，让助手帮你提炼要点、对比方案。'),
        item('团队协作', '创建知识库群组，邀请成员，审批申请，群组间数据隔离。'),
        item('答案溯源', '每条回答附带引用片段与相关度评分，让 AI 回答有据可查。'),
        item('安全保障', '验证成员身份，按小组划分文档的访问范围。'),
      ],
    },
    workflow: {
      tag: '工作流程', title: '四步开启智能知识服务', description: '让团队成员从同一份资料中查找和核对信息。',
      items: [
        item('创建群组，组建团队', '创建知识库群组，通过邀请码或审批机制邀请成员加入协作。'),
        item('上传文档，自动入库', '上传文档至群组知识库，系统自动完成切片、向量化与索引。'),
        item('提问检索，获取答案', '选好小组后直接提问，展开回答中的引用即可核对文档片段。'),
        item('AI 助手，持续对话', '继续追问细节，或让助手把讨论内容整理成清单。'),
      ],
    },
    cases: {
      tag: '应用场景', title: '团队可以怎样用 DocTrace', description: '把常用的行业资料变成可以随时提问的知识库。',
      items: [
        item('电力', '巡检手册、安全规程、故障排除问答'),
        item('金融', '合规检索、风控政策、产品知识库'),
        item('教育', '课程知识库、学员自助答疑'),
        item('制造', '技术文档、设备SOP、供应商资料'),
      ],
    },
    cta: {
      title: '创建团队的第一个知识库',
      description: '从一份熟悉的文档开始，试着问一个问题。', primary: '免费试用',
    },
    footer: {
      description: '融合 RAG 与 AI Agent 技术的企业级智能知识平台',
      items: links.map(link => ({ ...link, bottom: true })),
    },
    notice: { title: '最新公告', description: '在这里填写公告内容' },
    text: { title: '产品介绍', description: '在这里填写介绍内容' },
  }
  return {
    type, id: type, enabled: true, tag: '', title: '', accent: '', description: '',
    primary: '', secondary: '', items: [], ...presets[type],
  }
}

export function defaults(): Homepage {
  return {
    mode: 'DEFAULT',
    site: {
      name: 'DocTrace', title: '', description: '', logo: '', favicon: '', primary: '#5258d9',
      background: '', copyright: '© 2026 DocTrace. All rights reserved.', filing: '', filingUrl: '',
    },
    sections: (['nav', 'hero', 'features', 'workflow', 'cases', 'cta', 'footer'] as SectionType[]).map(section),
    html: '<main>\n  <h1>{{siteName}}</h1>\n  <p>企业级智能知识平台</p>\n  <a href="{{loginUrl}}">开始使用</a>\n</main>',
    css: 'body { margin: 0; font-family: system-ui; color: #1e293b; }\nmain { min-height: 100vh; display: grid; place-content: center; text-align: center; background: linear-gradient(#eef0ff, white); }\nh1 { font-size: clamp(40px, 8vw, 84px); margin: 0; }\na { margin: 16px auto; padding: 12px 24px; background: #5258d9; color: white; border-radius: 10px; text-decoration: none; }',
    url: '', showLogin: true,
  }
}

export function webUrl(value: string) {
  try {
    const url = new URL(value)
    return ['https:', 'http:'].includes(url.protocol) && !url.username && !url.password
  } catch { return false }
}

export function safeLink(value: string) {
  return webUrl(value) || value.startsWith('#') || (/^\/(?![\\/])/.test(value) && !/\s/.test(value)) ? value : '#'
}

export function imageUrl(value: string) {
  return webUrl(value) || /^data:image\/(png|jpeg|webp|gif);base64,[a-z0-9+/]+=*$/i.test(value) ? value : ''
}
