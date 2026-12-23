<div align="center">

<strong>简体中文</strong> | <a href="README_EN.md">English</a>

<br/>
<br/>

<img src="https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21"/>
<img src="https://img.shields.io/badge/Spring_Boot-3.5-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot 3.5"/>
<img src="https://img.shields.io/badge/Vue-3.5-4FC08D?style=for-the-badge&logo=vuedotjs&logoColor=white" alt="Vue 3.5"/>
<img src="https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" alt="PostgreSQL 16"/>
<img src="https://img.shields.io/badge/Elasticsearch-8.x-005571?style=for-the-badge&logo=elasticsearch&logoColor=white" alt="Elasticsearch 8.x"/>
<img src="https://img.shields.io/badge/License-MIT-yellow?style=for-the-badge" alt="License MIT"/>

</div>

<br/>

<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/DocTrace-AI_知识库-4A90D9?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB3aWR0aD0iMjQiIGhlaWdodD0iMjQiIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0ibm9uZSI+PGNpcmNsZSBjeD0iMTIiIGN5PSIxMiIgcj0iOSIgc3Ryb2tlPSJ3aGl0ZSIgc3Ryb2tlLXdpZHRoPSIxLjUiLz48Y2lyY2xlIGN4PSIxMiIgY3k9IjEyIiByPSI0IiBzdHJva2U9IndoaXRlIiBzdHJva2Utd2lkdGg9IjEuNSIvPjwvc3ZnPg==&logoColor=white&labelColor=2a6cb6"/>
    <img src="https://img.shields.io/badge/DocTrace-AI_知识库-4A90D9?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB3aWR0aD0iMjQiIGhlaWdodD0iMjQiIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0ibm9uZSI+PGNpcmNsZSBjeD0iMTIiIGN5PSIxMiIgcj0iOSIgc3Ryb2tlPSJ3aGl0ZSIgc3Ryb2tlLXdpZHRoPSIxLjUiLz48Y2lyY2xlIGN4PSIxMiIgY3k9IjEyIiByPSI0IiBzdHJva2U9IndoaXRlIiBzdHJva2Utd2lkdGg9IjEuNSIvPjwvc3ZnPg==&logoColor=white&labelColor=2a6cb6" alt="DocTrace"/>
  </picture>
</h1>

<p align="center">
  <strong>面向个人与企业团队的自托管知识库，基于 RAG 与 AI Agent 构建</strong>
</p>

<p align="center">
  从一份笔记到整个团队的文档库，提问时找到答案，核对时找得到原文。
</p>

<p align="center">
  <a href="#highlights">核心亮点</a> ·
  <a href="#architecture">系统架构</a> ·
  <a href="#features">功能模块</a> ·
  <a href="#stack">技术栈</a> ·
  <a href="#start">一键部署</a> ·
  <a href="#upgrade">升级与回滚</a> ·
  <a href="#api">API 概览</a> ·
  <a href="#structure">项目结构</a>
</p>

<br/>

---

## ✨ 为什么选择 DocTrace？

> 「上次数据库连接超时，最后改了哪项配置？」<br/>
> 「这两款车的左侧大灯用的是同一枚保险丝吗？手册上怎么写的？」

**DocTrace** 是一个可以部署在自己电脑或服务器上的 AI 知识库。你可以把笔记、产品手册、制度文件和项目记录放进同一个小组，直接用自然语言提问。系统通过 **RAG（检索增强生成）** 找到相关段落，再由模型结合证据回答。点击引用，就能核对来源文件和原文片段。

| 使用场景 | 你可能遇到的问题 | DocTrace 怎么帮你 |
| --- | --- | --- |
| 📚 **个人学习** | 记得看过某个知识点，却想不起在哪份讲义里 | 一个人也能建组，把课程 PDF 和 Markdown 笔记放在一起，按含义查找相关段落 |
| 📝 **个人资料管理** | 参数散落在几份说明书里，逐页对照很费时 | 一次询问多个型号，按答案中的引用回查各自的参数表 |
| 🛠️ **企业客服与售后** | 相似型号只差一个字符，选错手册就会答错 | 结合型号关键词与故障描述检索，问题有歧义时，助手可以先请用户确认 |
| 🏢 **部门协作与新人培训** | 制度、操作流程、故障复盘分散在不同部门 | 按部门或项目建立协作小组，成员在有权访问的资料中提问和追问 |

<br/>

<a id="highlights"></a>

## 🔥 核心亮点

<table>
<tr>
<td width="50%" valign="top">

### 📄 PDF 与 Word 图文解析

一份维修手册里，零件编号可能写在正文里，接线关系却只画在图上。

- 提取 PDF 文字层和 DOCX 原生表格
- 按页识别复杂 PDF、扫描页，按需处理 Word 内嵌图片
- 视觉模型可以复用对话模型，也可以独立配置

[查看解析策略与限制](docs/document-vision.md)

</td>
<td width="50%" valign="top">

### 🔍 语义与关键词混合检索

“左侧车灯不亮”和“左大灯故障”语义接近，**F37** 与 **F38** 却必须区分。

- pgvector 按语义查找相似片段
- Elasticsearch + IK 匹配型号、术语和编号
- RRF 融合两路排名，结合相邻片段补充上下文

</td>
</tr>
<tr>
<td width="50%" valign="top">

### 🤖 能主动追问的 AI 助手

基于 **Spring AI Alibaba ReactAgent**，助手可以在调用工具前先请用户澄清问题。

- 选择候选项、沿用原问题或自己填写
- 将等待确认的图状态保存到 PostgreSQL
- 用户答复后从检查点恢复，继续执行

</td>
<td width="50%" valign="top">

### ⏯️ 可停止、可重连的流式回答

长回答生成时，浏览器连接和后台生成任务各自管理。

- 刷新后接收已有全文，再继续接收增量
- 主动停止后保留已经生成的内容
- 重新生成时复用原问题，保留上一次回答

[查看消息保存与重连机制](docs/assistant-generation.md)

</td>
</tr>
</table>

<br/>

<a id="architecture"></a>

## 🏗️ 系统架构

```mermaid
flowchart TB
    subgraph client["前端"]
        UI["Vue 3 · Element Plus · Pinia"]
    end
    subgraph app["Spring Boot 应用"]
        AUTH["JWT 认证与小组权限校验"]
        DOC["文档管理"]
        ETL["异步解析与切片"]
        QA["知识库问答"]
        AGENT["ReactAgent 助手"]
        RAG["查询规划 → 混合检索 → 证据评估"]
    end
    subgraph store["存储与检索"]
        OBJ[("MinIO<br/>原始文件")]
        PG[("PostgreSQL + pgvector<br/>切片、向量、会话与检查点")]
        ES[("Elasticsearch + IK<br/>关键词索引")]
    end
    subgraph services["模型与可选工具"]
        VISION["视觉模型"]
        EMB["向量模型"]
        CHAT["对话模型"]
        WEB["You.com 搜索与网页阅读"]
    end
    UI -->|HTTP / SSE| AUTH
    AUTH --> DOC & QA & AGENT
    DOC --> OBJ
    DOC -->|异步入库| ETL
    ETL --> OBJ & EMB & PG & ES
    ETL -.->|需要识别图像时| VISION
    QA --> RAG
    AGENT -->|知识库模式| RAG
    AGENT -.->|普通对话按需联网| WEB
    AGENT --> PG & CHAT
    RAG --> PG & ES & EMB & CHAT
```

> **数据边界**　自托管时，原文件和索引保存在你配置的存储服务中。若使用外部模型，问题、文档片段或页面图片可能发送给模型供应商。系统管理员可在「AI 服务 → 视觉模型」关闭图片解析，文本向量化和问答仍会调用相应模型。

<br/>

<a id="features"></a>

## 📦 功能模块

### 🔐 账号与小组协作

- **个人使用**　注册后创建一个只有自己的小组，即可开始整理资料。也可以按课程、项目或主题分别建组。
- **企业团队**　小组拥有者可以邀请成员、审批加入申请和管理成员。组内角色为 `OWNER` 和 `MEMBER`，系统管理员属于独立的系统角色。
- **身份认证**　密码使用 BCrypt 哈希，登录采用 JWT 访问令牌和存储在 HttpOnly Cookie 中的刷新令牌。

### 📂 文档管理与异步入库

支持 **PDF、DOCX、Markdown、TXT**。旧版 `.doc` 需要先另存为 `.docx`。大文件支持并发分片、失败重试和断点续传。

```text
初始化上传 → 上传缺失分片 → 合并到 MinIO
                              ↓
                   解析正文、表格和图片
                              ↓
                        清洗与切片
                       ↙          ↘
               pgvector 向量索引   Elasticsearch 关键词索引
```

上传完成后可在文档列表查看处理状态。等到「就绪」再提问，入库失败的文档可以单独重试。

### 🧠 知识库问答

1. **查询规划**　根据问题选择直接检索、改写或拆分。例如，对比两个型号时，可以分别查找各自的手册。
2. **混合召回**　针对每条查询并行执行向量与关键词检索。单路异常时，仍可使用另一路返回的候选。
3. **证据评估**　区分无证据、弱证据、部分覆盖和充分覆盖。资料只回答了一半时，指出仍然缺少的信息。
4. **引用溯源**　查看来源文件和引用片段，在问答记录中回顾之前的回答。

### 💬 AI 助手

| 模式 | 可用工具 | 典型问题 |
| --- | --- | --- |
| 普通对话 `CHAT` | 主动澄清、自动按需搜索与阅读网页 | 「查一下这个产品最近发布的更新，附上网页出处。」 |
| 知识库检索 `KB_SEARCH` | 主动澄清、指定小组的知识库检索 | 「按我们上传的服务手册，这次故障应该先检查哪里？」 |

管理员在「AI 服务 → 联网搜索」启用并配置服务后，普通对话会自动按需联网，无需手动切换。知识库模式只检索当前小组文档。两种模式均可通过 `askUser` 追问。联网工具可用时，助手只读取近期普通对话，避免将知识库内容和混合会话摘要带入联网请求。

**刷新、停止和服务重启的行为不同。** 刷新或切换会话时，后台仍可能继续生成并产生费用。点击停止才会请求取消。当前生成任务运行在单个后端进程内，进程异常退出后只能保留最近落库的文字，用户可以重新生成。

<br/>

<a id="stack"></a>

## 🛠️ 技术栈

### 后端与基础设施

| 层次 | 技术 | 用途 |
| --- | --- | --- |
| 应用框架 | Java 21 · Spring Boot 3.5.0 · Spring MVC | REST API、虚拟线程与 SSE 流式响应 |
| AI 与 Agent | Spring AI 1.1.2 · Spring AI Alibaba 1.1.2.0 | 对话、向量化、工具调用与图执行 |
| 数据访问 | MyBatis-Plus 3.5.15 · PostgreSQL 16 | 业务数据、会话、问答记录和检查点 |
| 混合检索 | pgvector · Elasticsearch 8.x · IK | HNSW 余弦相似度检索与中文全文检索 |
| 文件与解析 | MinIO · PDFBox 2.0.31 · Apache POI 5.2.5 | 对象存储、PDF 和 Word 解析 |
| 身份认证 | JJWT 0.12.6 · Spring Security Crypto | 令牌签发、校验和密码哈希 |

### 前端

| 层次 | 技术 |
| --- | --- |
| 框架与构建 | Vue 3.5 · TypeScript 6 · Vite 8 |
| 路由与状态 | Vue Router 5 · Pinia 3 |
| 界面与内容 | Element Plus · marked · DOMPurify |
| 网络请求 | Axios · Fetch · SSE |

<br/>

<a id="start"></a>

## 🚀 快速开始 · Linux 一键部署

- **机器**：可联网的 Linux 主机或虚拟机，个人试用建议 **2 核 CPU、4 GB 内存、20 GB 可用磁盘**。
- **环境**：提前安装并启动 [Docker Engine](https://docs.docker.com/engine/install/)，安装 [Docker Compose v2 插件](https://docs.docker.com/compose/install/linux/)，准备 Bash、curl、OpenSSL、tar、flock 等[基础工具](docs/linux-install.md#运行前)。
- **模型**　安装时填写支持 **512 维** 的向量服务地址、模型名和 API Key。第 2 步默认选 3，可在安装后配置对话、视觉和联网服务。

**已有部署请直接看[升级与回滚](#upgrade)。** 全新安装时，在 Bash 终端运行[安装脚本](install.sh)。Caddy 托管前端页面、代理 API 并管理 HTTPS 证书。前后端、数据库、检索和存储服务均在容器中运行。

```bash
bash <(curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh)
```

数据库和 MinIO 的账号、密码及 JWT 密钥可按回车随机生成。第一步请根据浏览器所在位置选择访问方式。

| 在哪里打开网页 | 第一步怎么选 | 默认访问地址 |
| --- | --- | --- |
| Linux 本机 | `1` 或直接回车 | http://127.0.0.1:18081 |
| Windows 宿主机访问虚拟机 | `2` 局域网访问 | `http://虚拟机IP:18081` |
| 云服务器公网访问 | `3` 公网 HTTPS，自动签发和续期 | `https://你的域名` 或 `https://公网IPv4` |
| 先在内网测试 HTTPS | `4` 内网 HTTPS，导入本地 CA | `https://内网IPv4` 或 `https://localhost` |

首次安装时，第 7 步设置管理员账号。若按回车生成密码，请立即保存，终端只显示一次。看到「DocTrace 已就绪」后，可从首页登录管理后台。使用知识库请另行注册普通账号。

**系统管理员 → AI 服务**　可调整对话模型、接口地址、API Key 和 Temperature，启用或关闭联网搜索与网页阅读，配置视觉模型和每千 Token 的输入、输出费率。新请求和新解析任务使用最新设置，历史费用保留。测试和验证保存会调用服务，可能产生费用。向量服务继续使用部署环境变量。

后台覆盖配置加密保存在 PostgreSQL。妥善备份 `secrets.env` 中自动生成的 `DT_CONFIG_KEY`，恢复数据库时需使用原密钥。详见[配置优先级与恢复](docs/configuration.md#ai-服务热更新)。

如果改过端口，请使用实际端口。选项 `2` 会监听所有 IPv4 网卡，仅在可信网络中使用。

<a id="upgrade"></a>

### 已有服务器 · 升级与回滚

**已使用 Caddy 的服务器直接执行更新，无需迁移入口或重新申请证书。** 更新时复用原域名、HTTPS 证书卷、模型配置和数据卷。请使用原安装用户，在维护窗口执行。推送 GitHub 后，服务器仍需手动更新。

**首次升级到支持 AI 服务配置的版本**　旧脚本即使已有 `update` 也可能拒绝新增的 Compose 变量。请使用新版源码中的脚本，或在新版发布后另存新版脚本，保留旧脚本供回滚。下面以 root 默认目录为例，普通用户请改成 `$HOME/.local/share/doctrace`，自定义安装请填原路径。

```bash
cd /opt/doctrace || exit 1
bash install.sh status
curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh -o update-doctrace.sh
less update-doctrace.sh
bash update-doctrace.sh backup && bash update-doctrace.sh update
bash install.sh version
```

请逐条执行，确认下载和检查通过后再运行脚本。已有新版源码包时，也可在解压目录执行 `DOCTRACE_HOME=/opt/doctrace bash install.sh update`。若数据库中还没有管理员，更新后可选择立即创建或稍后补建。

**后续更新**　进入原安装目录，执行 `bash install.sh update`。脚本先备份源码、配置和 PostgreSQL，再构建新镜像。切换前后端时会短暂停机，健康检查失败时会尝试恢复原应用。

| 在安装目录执行 | 用途 |
| --- | --- |
| `bash install.sh version` | 查看当前部署的内容摘要 |
| `bash install.sh status` | 查看容器运行状态 |
| `bash install.sh backup` | 暂停业务并备份数据库、文档、索引卷和 HTTPS 证书等，完成后恢复服务 |
| `bash install.sh rollback` | 切回上一版应用和脚本，保留当前数据库及上传文件 |
| `bash install.sh init-admin` | 补建首个系统管理员，已有管理员时跳过 |

更新前的自动备份不含文档原件。重要数据请先单独执行 `backup` 并将备份加密保存到其他主机。详见[升级与备份指南](docs/linux-install.md#已有服务器升级)。

[安装要求与常用命令](docs/linux-install.md) · [本地开发指南](docs/local-development.md) · [环境变量说明](docs/configuration.md)

<a id="example"></a>

<details>
<summary><b>用一份示例文档验证知识库问答</b></summary>

服务启动后，可以用下面两行示例数据走一遍流程。仓库没有预装这些资料。

1. 注册并登录，在「协作小组」创建一个小组。
2. 将下面的内容保存为 `配件手册.md`，在「文档管理」选择刚才的小组并上传。

   ```markdown
   # 车灯保险丝对照表

   - 晨星 310 的左侧大灯使用 F37 保险丝。
   - 远航 720 的左侧大灯使用 F81 保险丝。
   ```

3. 等文档状态变为「就绪」，在「知识库问答」选择同一小组，询问「晨星 310 和远航 720 的左侧大灯保险丝编号分别是什么？」
4. 核对回答中的 **晨星 310 → F37** 和 **远航 720 → F81**，再打开引用，确认文件名和片段与上传内容一致。

再试着询问「右侧大灯用哪枚保险丝？」这份示例没有提供右侧数据。检查回答是否说明证据不足，可以帮助你判断什么时候需要补充资料。

</details>

<br/>

<a id="api"></a>

## 📡 API 概览

以下路径均以应用根地址为起点。登录后，受保护的接口通过 `Authorization: Bearer <accessToken>` 传递访问令牌。

### 🔐 认证与小组

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/api/auth/register` | 注册 |
| POST | `/api/auth/login` | 登录并获取访问令牌 |
| POST | `/api/auth/refresh` | 使用刷新 Cookie 换取访问令牌 |
| GET | `/api/groups/my` | 查看自己的小组、已加入的小组和邀请 |
| POST | `/api/groups` | 创建小组 |
| POST | `/api/groups/join-requests` | 提交加入申请 |
| POST | `/api/groups/{groupId}/invitations` | 邀请成员 |

### 📄 文档与知识库问答

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/api/documents/upload/init` | 初始化分片上传 |
| GET | `/api/documents/upload/{uploadId}` | 查询已上传分片 |
| POST | `/api/documents/upload/chunks` | 上传分片 |
| POST | `/api/documents/upload/{uploadId}/complete` | 提交合并 |
| GET | `/api/documents/{documentId}/preview` | 预览文档 |
| POST | `/api/documents/{documentId}/retry-ingestion` | 重试入库 |
| POST | `/api/qa/ask` | 同步问答 |
| POST | `/api/qa/stream-ask` | 流式问答 |
| GET | `/api/qa/records` | 查询问答记录 |

### 🤖 AI 助手

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | `/api/assistant/sessions` | 创建会话 |
| GET | `/api/assistant/sessions/{sessionId}/context` | 加载会话上下文 |
| GET | `/api/assistant/chat/capabilities` | 查询当前可用能力 |
| POST | `/api/assistant/chat/stream` | 开始流式生成 |
| POST | `/api/assistant/chat/resume` | 提交确认结果，恢复等待用户回答的任务 |
| GET | `/api/assistant/chat/streams/{runId}` | 重新订阅正在生成的回答 |
| POST | `/api/assistant/chat/stop` | 停止生成并保存当前内容 |

<br/>

<a id="structure"></a>

## 📁 项目结构

```text
DocTrace/
├── DocTrace-backend/
│   ├── deploy/                         # Docker Compose 与环境变量模板
│   ├── src/main/java/com/doctrace/rag/
│   │   ├── auth/                       # 登录、认证与令牌
│   │   ├── user/                       # 账号与用户管理
│   │   ├── group/                      # 小组、邀请与加入审批
│   │   ├── document/                   # 分片上传、文档管理与预览
│   │   ├── ingestion/                  # 文档解析、切片与入库
│   │   ├── engine/                     # 存储、搜索及网页工具
│   │   ├── qa/                         # 查询规划、混合检索与问答
│   │   ├── assistant/                  # Agent、记忆、确认与流式生成
│   │   ├── settings/                   # AI 服务配置、凭据加密和运行时切换
│   │   ├── metrics/                    # 模型用量与费用统计
│   │   └── common/                     # 公共组件
│   ├── src/main/resources/             # 配置、提示词与 MyBatis 映射
│   └── src/test/                       # 后端测试
├── DocTrace-frontend/
│   └── src/
│       ├── api/                        # API 与流式请求
│       ├── views/                      # 文档、问答、助手、小组及管理页面
│       ├── stores/                     # Pinia 状态管理
│       └── components/                 # 公共组件
├── docs/                               # 配置、图文解析与流式恢复说明
└── sql/                                # 建表与增量迁移脚本
```

## 📖 使用文档

- [Linux 一键部署与管理](docs/linux-install.md)
- [本地开发指南](docs/local-development.md)
- [运行配置与环境变量](docs/configuration.md)
- [PDF 与 Word 视觉解析](docs/document-vision.md)
- [流式生成、停止与重连](docs/assistant-generation.md)
- [Docker Compose 部署](DocTrace-backend/deploy/README.md)

## 💡 常见问题

<details>
<summary>为什么有文档却搜不到？</summary>

先核对选择的小组和文档状态。文档必须处理到「就绪」才能检索。扫描件还需要可用的视觉模型。若只有型号或编号搜不到，检查 Elasticsearch 的 IK 插件；若语义相近的问题搜不到，检查向量服务与数据库列的维度。

</details>

<details>
<summary>如何启用网页搜索？</summary>

在后端设置 `YOUCOM_ENABLED=true` 和 `YOUCOM_API_KEY`，重启服务后使用 AI 助手的普通对话模式。网页搜索默认关闭。检索知识库时不会使用网页工具。

</details>

<details>
<summary>管理员账号怎么创建？</summary>

Linux 全新安装时，第 7 步设置系统管理员。用户名默认 `admin`，密码可自设或按回车随机生成，随机密码只显示一次。旧版升级后可在安装目录执行 `bash install.sh init-admin` 补建。已有管理员时不会重置密码。详见[首次登录](docs/linux-install.md#首次登录)。

单独运行 `dev` 后端时，可用 `ARGUS_RAG_DEV_ADMIN_PASSWORD` 初始化首个管理员。已有账号的密码和权限不会因此被覆盖。

</details>

## 🤝 参与贡献

欢迎提交 Issue 和 Pull Request。反馈检索或解析问题时，请附上可公开的最小示例、复现步骤和预期结果，移除密钥及内部业务数据。

提交前可在仓库根目录执行以下检查。

```bash
(cd DocTrace-backend && ./mvnw test)
(cd DocTrace-frontend && npm run build)
```

## 📄 License

本项目采用 MIT 协议。

---

<p align="center">
  <sub>DocTrace · 从问题找到答案，从引用回到原文。</sub>
</p>
