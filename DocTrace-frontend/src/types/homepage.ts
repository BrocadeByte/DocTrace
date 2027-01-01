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
      tag: 'RAG + Agent · 企业级智能知识平台', title: '让每一次提问', accent: '都有据可查',
      description: '基于检索增强生成与 AI Agent 技术，将企业私有知识库与大语言模型深度融合，实现精准溯源、自主编排的可信智能知识服务。',
      primary: '开始使用', secondary: '进入工作台',
      items: [item('混合检索', '关键词 + 语义向量'), item('智能体', '多轮对话与工具调用'), item('图文解析', '文本、表格与图片')],
    },
    features: {
      tag: '核心功能', title: '覆盖知识管理全链路', description: '从文档入库到 AI 对话，一站式构建企业智能知识服务体系',
      items: [
        item('文档知识管理', '上传多种格式文档，自动切片、向量化、索引入库，支持断点续传。'),
        item('知识库问答', '群组内提问，混合检索（关键词 + 语义向量）驱动 LLM 生成可溯源回答。'),
        item('AI 智能助手', '多轮对话 Agent，支持 SSE 流式输出、工具编排与短期记忆管理。'),
        item('团队协作', '创建知识库群组，邀请成员，审批申请，群组间数据隔离。'),
        item('答案溯源', '每条回答附带引用片段与相关度评分，让 AI 回答有据可查。'),
        item('安全保障', '使用 JWT 验证登录身份，使用 BCrypt 对密码进行哈希处理。'),
      ],
    },
    workflow: {
      tag: '工作流程', title: '四步开启智能知识服务', description: '从零到一，快速构建企业级 RAG 应用',
      items: [
        item('创建群组，组建团队', '创建知识库群组，通过邀请码或审批机制邀请成员加入协作。'),
        item('上传文档，自动入库', '上传文档至群组知识库，系统自动完成切片、向量化与索引。'),
        item('提问检索，获取答案', '在知识库内提问，混合检索驱动 LLM 生成带引用的可信回答。'),
        item('AI 助手，持续对话', 'Agent 自主编排工具调用，流式输出，短期记忆管理。'),
      ],
    },
    cases: {
      tag: '应用场景', title: '赋能各行各业', description: '灵活适配不同业务场景，释放企业知识资产价值',
      items: [
        item('电力', '巡检手册、安全规程、故障排除问答'),
        item('金融', '合规检索、风控政策、产品知识库'),
        item('教育', '课程知识库、学员自助答疑'),
        item('制造', '技术文档、设备SOP、供应商资料'),
      ],
    },
    cta: {
      title: '准备好构建您的', accent: '智能知识平台了吗？',
      description: '立即体验企业级 RAG + Agent 解决方案，让每一次提问都有据可查。', primary: '免费试用', secondary: '查看演示',
    },
    footer: {
      description: '融合 RAG 与 AI Agent 技术的企业级智能知识平台',
      items: [
        ...links.map(link => ({ ...link, group: '产品' })),
        ...['REST API', 'SSE 流式', '认证鉴权'].map(title => item(title, '', '#', '接口')),
        ...['项目文档', '架构设计', '更新日志'].map(title => item(title, '', '#', '关于')),
      ],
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
