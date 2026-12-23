# DocTrace 运行配置

| 启动方式 | 生效的环境 | 配置来源 |
| --- | --- | --- |
| IDEA 运行 DocTraceBackendApplication | local | 本地 application-local.yml 和进程环境 |
| 部署 JAR | dev | 设置 SPRING_PROFILES_ACTIVE=dev，由运行环境注入变量 |

两种方式都加载公共 application.yml。同一端口只启动一份后端。确保使用 JDK 21，重新导入 Maven，取消运行参数中的其他 profile。修改 Windows 用户环境变量后重启 IDE 和启动它的工具箱。前端在 DocTrace-frontend 下运行 npm run dev，默认端口 5173，代理到 8080。

## AI 服务热更新

系统管理员在「AI 服务」中按项保存。当前支持单后端实例。保存后先提交 PostgreSQL 事务，再替换进程内的客户端和费率快照，无需写入 YAML、更新容器环境或重启。新请求读取最新配置，已开始的请求继续使用原快照。多个后端实例之间不会主动同步。

| 页面 | 可修改内容 | 生效范围 |
| --- | --- | --- |
| 对话模型 | OpenAI 兼容或 DashScope 原生接口、基础地址、API Key、模型名称、Temperature | 新问答、助手和摘要。Temperature 留空使用服务默认值 |
| 联网搜索 | 开关、You.com 兼容搜索和网页提取地址、共用 Key | 普通对话自动按需联网，新消息、重试和澄清后继续生成时读取当前配置 |
| 视觉模型 | 开关、复用对话接口或配置独立的 OpenAI 兼容服务 | 新打开的文档解析会话。已入库文档需重新解析才会更新图片内容 |
| 模型费率 | 按模型名称精确匹配，`*` 作为默认费率 | 每千 Token 输入和输出人民币单价。只影响后续用量记录，历史不重算 |

费用按现有问答和助手用量记录估算。助手按本轮消息和回答的字符数估算 Token，无法覆盖全部模型调用、网页或向量服务账单。默认单价沿用项目原值，请按实际合同调整。

- **优先级**　每页独立保存。已保存的整项配置优先于启动时的环境变量。选择「恢复默认」会清除该项覆盖值，回到部署默认值，可能停用服务。修改环境变量需要重启后端。向量模型、地址、维度和 API Key 始终从部署配置读取，后台不显示或修改它们。切换向量模型前需评估已有向量是否要重建。
- **验证**　「测试连接」不保存。保存启用的服务会再次发起真实请求，可能计费。联网验证会搜索和读取 example.com，视觉验证使用内置测试图片。测试失败或版本过期会保留原设置。关闭服务不请求供应商。在同一地址保留原 Key 时输入框留空，更换地址或供应商需重新输入。仅向可信服务发送凭据，使用 HTTPS 登录后台。
- **地址**　OpenAI 兼容服务填写基础地址，可带末尾 `/v1`。默认允许公网 HTTPS 标准端口和原部署地址。内网模型可由部署者设置 `DOCTRACE_TRUSTED_AI_ORIGINS`，例如 `http://model:8000,https://gateway.internal:8443`，只写来源。搜索与阅读服务部署时应使用 HTTPS。更改可信来源需要重启。
- **加密与恢复**　配置内容使用 AES-256-GCM 加密。后端启动时需要创建 `ai_service_settings` 和 `ai_service_settings_audit` 的权限。审计仅记录分组、版本、操作者、动作和时间。Linux 单机脚本自动生成 `DT_CONFIG_KEY`。手动部署可用 `openssl rand -hex 32` 生成一次，将结果安全保存为 `DOCTRACE_CONFIG_KEY`。迁移时需使用原密钥。不配置密钥且没有已保存的密文时只读，存在无法解密的配置时会阻止启动。将数据库与密钥分别妥善保管，包含两者的整机备份需限制访问。

## local

配置位于 DocTrace-backend/src/main/resources/application-local.yml。已有文件请保留，新环境可复制同目录的 application-local.yml.example 并修改地址、端口、账号、数据库密码及模型名。密钥引用保留为环境变量。该私有文件被 Git 忽略，编译时进入 target/classes，Maven 打包时从 JAR 排除。不要分享源码目录的完整压缩包或 target 目录。

| Windows 用户变量 | 用途 |
| --- | --- |
| DOCTRACE_CONFIG_KEY | AI 配置加密密钥，64 位十六进制字符 |
| DOCTRACE_CHAT_API_KEY | OpenAI 兼容对话服务的部署默认值 |
| DOCTRACE_EMBEDDING_API_KEY | 向量服务，未设置时兼容 ARGUS_EMBEDDING_API_KEY，避免设置空字符串 |
| DOCTRACE_JWT_SECRET | JWT 签名，至少 32 字节 |
| DOCTRACE_MINIO_ACCESS_KEY、DOCTRACE_MINIO_SECRET_KEY | 对象存储凭据 |

Windows 用户环境变量对该用户的其他程序可见。

## 配置 You.com 联网搜索

local 和 dev 共用后端 application.yml 中的 `web-search`。默认关闭。搜索和阅读共用 `YOUCOM_API_KEY`，设置 `YOUCOM_ENABLED=true` 即可启用，无需再申请阅读密钥。[You.com 接口说明](https://you.com/docs/quickstart)列出了 Search 和 Extract 两个端点。覆盖地址时只使用受信任的兼容服务，密钥会随请求发送。

| 变量 | 默认值 | 用途 |
| --- | --- | --- |
| WEB_SEARCH_PROVIDER | youcom | 选择已实现的供应商，目前仅提供 You.com |
| YOUCOM_URL | https://ydc-index.io/v1/search | 按关键词检索 |
| YOUCOM_FETCH_URL | https://ydc-index.io/v1/extract | 按 URL 提取正文，与搜索独立计费 |
| YOUCOM_TOP_K、WEB_MAX_QUERIES | 10、3 | 单次工具合并后的来源上限、并行查询词数 |
| WEB_MAX_SEARCH_REQUESTS、WEB_MAX_FETCH_CALLS | 5、5 | 每轮关键词请求预算、阅读网址预算 |
| WEB_MAX_CONTENT_LENGTH、WEB_MAX_TOTAL_CONTENT_LENGTH | 12000、30000 | 单页正文及全轮资料的字符预算，不含 JSON 包装等开销 |
| WEB_TIMEOUT_SECONDS | 10 | 单次供应商请求超时秒数 |
| WEB_MAX_CONCURRENCY、WEB_GLOBAL_CONCURRENCY | 3、12 | 单轮并行查询和单个应用实例的并发上限 |

1. 登录 [You.com API Keys](https://you.com/platform/api-keys)，点击 **Create API Key**。可命名为 DocTrace-local 并设置消费上限。立即复制完整密钥，离开页面后无法再次查看。[官方密钥指南](https://you.com/docs/administration/api-keys)
2. 在 Windows 中搜索“编辑账户的环境变量”，在用户变量中新增 `YOUCOM_API_KEY`，值为刚复制的密钥。项目使用这一名称，官方示例中的 YDC_API_KEY 不会自动生效。无需配置前端变量。
3. 重新打开 PowerShell，使用公开关键词验证密钥。以下命令会调用一次官方搜索服务，不会打印密钥。

```powershell
if (!$env:YOUCOM_API_KEY) { throw '请检查用户环境变量并重新打开终端' }
$result = Invoke-RestMethod -Method Post -Uri 'https://ydc-index.io/v1/search' -Headers @{'X-API-Key'=$env:YOUCOM_API_KEY} -ContentType 'application/json' -Body '{"query":"Spring Boot documentation","count":3}'
$result.results.web | Select-Object title, url
```

4. 看到网页标题和链接后，如需启用搜索服务，在用户变量中添加 `YOUCOM_ENABLED=true`。可选设置 `YOUCOM_URL` 和 `YOUCOM_TOP_K`。关闭再打开 IDEA 或终端，重启后端。使用 Docker Compose 时在服务器 B 的私有环境文件设置同名变量，重新创建后端容器。

管理员启用并配置联网服务后，AI 助手的普通对话自动获得搜索和网页阅读能力。无需手动开启，助手按需搜索或阅读本轮提供的公开网址。服务关闭或未配置时，仍可正常对话。查询词和阅读网址会发送给供应商，请勿提交敏感信息或带有授权参数的链接。网页由供应商远程获取，应用校验初始网址和供应商声明的返回网址，无法逐跳检查供应商内部的重定向。知识库模式拒绝联网参数，对话模型和向量模型仍按各自配置调用。

确认卡片在检索前保存快照，恢复时沿用原模式和群组，联网能力由后端按当前配置决定。两种模式都保留检索前的 askUser 追问。SSE 的 `tool` 事件展示本轮进度。完成后只把已引用的来源编号、标题、域名和 URL 以及本轮联网工具是否可用写入消息的 `structured_payload`，不保存完整网页和工具执行明细。联网会话本身沿用原消息表。

## dev 部署变量

[服务端变量模板](../DocTrace-backend/deploy/env/server-b.env.example)列出部署参数。Spring Boot 直接启动时请由进程管理器或终端设置环境变量，单独放置 .env 不会自动加载。使用 Compose 时复制到 deploy/.env.server-b，通过 --env-file 指定。服务器 A 使用独立的 [基础服务模板](../DocTrace-backend/deploy/env/server-a.env.example)。不要将私有环境文件加入 Git。

| 变量 | 说明 |
| --- | --- |
| SERVER_PORT、SERVER_ADDRESS | 应用监听端口默认 8080，地址由 Spring Boot 绑定。Compose 通过 BACKEND_PORT 和 FRONTEND_PORT 设置对外端口 |
| DB_URL、DB_USERNAME、DB_PASSWORD | JDBC 地址、用户名和密码。Compose 要求完整 DB_URL，格式为 jdbc:postgresql://主机:端口/库名。直接启动也可用 DB_HOST、DB_PORT、DB_NAME 组合。首次建库执行 sql/schema.sql |
| DOCTRACE_CONFIG_KEY、DOCTRACE_TRUSTED_AI_ORIGINS | 后台配置加密密钥与可选可信服务来源，见上文 |
| ARGUS_RAG_JWT_SECRET | 必填，至少 32 字节的随机签名密钥，不同环境独立设置 |
| REFRESH_COOKIE_SECURE、JWT_ISSUER、JWT_ACCESS_MINUTES、JWT_REFRESH_DAYS、REFRESH_COOKIE_NAME | 默认 HTTPS Cookie，纯 HTTP 本地调试可将 REFRESH_COOKIE_SECURE 设为 false |
| MINIO_ENDPOINT、MINIO_ACCESS_KEY、MINIO_SECRET_KEY、MINIO_BUCKET | 完整服务 URL、应用访问凭据和桶名。建议给应用单独分配权限 |
| ES_HOST、ES_PORT、ES_SCHEME、ES_INDEX_NAME | Elasticsearch 主机、端口、协议和索引名。主机不带协议，默认端口 9200 |
| CHAT_PROVIDER、CHAT_MODEL | 默认 dashscope 和 qwen-plus。选择 openai 时同时指定兼容服务的真实模型名 |
| DASHSCOPE_API_KEY、DASHSCOPE_BASE_URL | 使用 DashScope 对话时提供，地址可覆盖 |
| CHAT_API_KEY、CHAT_BASE_URL | 选择 openai 时提供。基础地址与 SDK 路径分开，避免重复 /v1 |
| EMBEDDING_API_KEY、EMBEDDING_BASE_URL、EMBEDDING_PATH、EMBEDDING_MODEL、EMBEDDING_DIMENSIONS | 独立配置向量服务，默认路径 /v1/embeddings。维度默认 512，须与 pgvector 表和现有向量一致。直接启动兼容 OPENAI_API_KEY 和 OPENAI_BASE_URL |
| DOCUMENT_VISION_ENABLED、DOCUMENT_VISION_MODEL | 默认开启，未指定视觉模型时复用对话模型。独立服务同时设置 DOCUMENT_VISION_BASE_URL 和 DOCUMENT_VISION_API_KEY |
| DOCUMENT_VISION_MAX_IMAGES、DOCUMENT_VISION_TIMEOUT_SECONDS、DOCUMENT_VISION_MAX_CONCURRENCY | 图像上限、超时秒数和并发限制 |
| YOUCOM_ENABLED、YOUCOM_URL、YOUCOM_API_KEY、YOUCOM_TOP_K | 联网搜索默认关闭，启用时设置密钥和受信任的服务地址 |
| ARGUS_RAG_DEV_ADMIN_PASSWORD | 选填，仅在 dev 首次创建管理员时设置，也可配置同前缀的 USERNAME、EMAIL、DISPLAY_NAME 和 USER_CODE。不会覆盖已有用户 |
| ARGUS_RAG_DEV_ADMIN_PASSWORD_FILE | Linux 安装器传入的一次性密码文件路径。设置后优先读取文件，文件不存在时跳过创建。安装器确认管理员身份后删除文件 |
| VITE_API_BASE_URL、VITE_DEV_PROXY_TARGET、VITE_DEV_PORT | 仅供前端的公开参数。生产构建时设置 API 路径，后两项用于 Vite 开发服务器。禁止把密钥放入 VITE_ 变量 |

Linux 启动脚本可以按上表分组提示。凭据使用隐藏输入，避免输出到日志、命令行参数和前端进程。先验证必填项，再以 dev 环境启动后端。部署示例仅供开发联调，Elasticsearch 关闭了认证，请限制网络访问。
