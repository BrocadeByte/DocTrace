# Linux 单机部署

Linux 单机部署使用五个容器，分别运行 Caddy、应用后端、PostgreSQL + pgvector、Elasticsearch + IK 和 MinIO。HTTP 和 HTTPS 共用一个 Caddy 入口，直接托管 Vue 页面并将 `/api/` 请求转发给后端，支持 SSE 流式回答。入口的请求体上限为 60 MiB。

## 运行前

- 需要 Bash、已启动的 [Docker Engine](https://docs.docker.com/engine/install/)、支持 `docker compose up --wait --wait-timeout` 的 [Compose v2 插件](https://docs.docker.com/compose/install/linux/)，以及下方列出的命令和常用 Linux 基础工具。HTTPS 模式使用 [`!override`](https://docs.docker.com/reference/compose-file/merge/#replace-value)，要求 Compose 2.24.4 或更新版本。脚本不会修改宿主机防火墙、内核参数或证书信任库。
- 个人试用建议从 **2 核 CPU、4 GB 内存、20 GB 可用磁盘** 起步。首次编译镜像、批量解析文档或与其他服务共用主机时，建议预留更多内存和磁盘空间。
- 镜像内构建 Java 和 Vue。首次运行需要能访问镜像仓库、Maven、npm、Debian、GitHub、Go 模块代理和 IK 下载源。源码包不含这些依赖。
- 准备向量服务的 API Key。对话服务可在安装后设置。向量模型需支持 **512 维**，与 `sql/schema.sql` 一致。两个接口可以来自不同供应商。
- HTTP 默认仅监听本机。局域网选项会通过 HTTP 绑定所有 IPv4 接口，仅在可信网络使用。云服务器公网访问请选择 HTTPS。

在 Bash 中运行以下命令，检查当前用户能否访问 Docker、Compose 是否支持等待服务就绪，以及本机是否缺少工具。

```bash
docker info >/dev/null && echo "Docker 可用"
docker compose version
docker compose up --help | grep -E -- '--wait( |$|-timeout)'
for tool in curl openssl tar gzip flock stat sed awk grep wc sha256sum cmp; do
  command -v "$tool" >/dev/null || echo "缺少命令 $tool"
done
```

## 安装

在源码根目录执行以下命令。

```bash
bash install.sh
```

也可以直接从 GitHub 启动。请先核对脚本来源和内容。以下命令读取 master 最新版本，下载源码时使用 GitHub 的 codeload 服务。

```bash
bash <(curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh)
```

root 默认使用 `/opt/doctrace`，普通用户使用 `$HOME/.local/share/doctrace`。可在首次运行前指定独立空目录，例如 `DOCTRACE_HOME=/srv/doctrace bash install.sh`。后续用同一个 Linux 用户和安装目录管理。

| 步骤 | 填写内容 |
| --- | --- |
| 访问范围 | 本机 HTTP 选 1，局域网 HTTP 选 2，公网 HTTPS 选 3，内网 HTTPS 测试选 4 |
| 对话模型 | 默认选 3，在后台配置对话、视觉和联网服务。选 1 填 OpenAI 兼容服务的根地址、模型名和 Key，或选 2 使用 DashScope 原生接口 |
| 向量模型 | 默认使用 DashScope 兼容接口与 text-embedding-v3，填写该服务的 Key。其他服务可调整 URL、路径和模型名 |
| 视觉模型 | 默认关闭图片解析。可复用具备图片理解能力的对话模型，也可单独填写兼容接口 |
| 联网搜索 | 默认关闭，选 2 后输入 You.com Key |
| 本机服务凭据 | 数据库用户名、密码、MinIO 用户名、密码和 JWT 签名密钥逐项填写。每项按回车都能独立随机生成 |
| 系统管理员 | 用户名默认 `admin`。输入两次自设密码，或按回车生成随机密码。随机密码只在当前终端显示一次，请立即保存 |
| 确认 | 回车开始部署，选 2 取消 |

### 首次登录

安装器确认管理员已就绪后，从首页用第 7 步的用户名和密码登录，默认进入用户管理。管理员可启停账号、查看用量统计。要创建群组、上传文档或提问，请另行注册普通账号。

管理员用户名允许 1 到 64 位英文字母、数字、下划线和短横线。自设密码须包含英文字母和数字，至少 12 位，最多 72 个 UTF-8 字节，不能包含空白或控制符。

安装期间，密码临时保存在私有安装目录的 `app/admin-init/password`，后端只读挂载该目录。安装器确认数据库中的管理员身份后删除密码文件。若部署中断，请保留安装目录并用 `bash install.sh start` 重试。请勿分享或提交安装目录。

第 7 步仅在全新安装时执行。升级时如果没有管理员，可以选择补建或跳过，也可稍后执行 `bash install.sh init-admin`。补建会短暂重建后端容器。已有管理员时保留原账号和密码，不会提升普通账号的权限。

### 模型和服务凭据

OpenAI 兼容对话服务默认请求 `/v1/chat/completions`。向量接口默认请求 `/v1/embeddings`。安装器会移除基础地址末尾的 `/v1`，向量接口若有自定义路径请单独填写。容器里的 localhost 指向容器自身。使用本机模型时请提供容器能访问的地址。

密钥隐藏输入，安装器不把它们写入源码或命令行。配置文件采用单引号格式，不支持单引号、反斜杠及控制字符。自定义密码至少 12 位，JWT 密钥至少 32 位，建议直接回车使用 OpenSSL 生成。供应商 API Key 无法随机生成。它们和用户提供的 API Key 会以明文保存至安装目录中的 `secrets.env`，权限 600。Docker 管理员可以读取容器环境变量。请安全备份配置，不要提交、截图或分享完整配置和日志。

### 管理员配置 AI 服务

选择第 2 步的选项 3 后，安装器会跳过第 4、5 步的输入。安装完成后，用系统管理员账号进入「AI 服务」，先填写对话模型和密钥，点击「验证并保存」，再按需配置联网和图片识别。测试和保存启用的服务会调用供应商。未配置对话模型时，问答和助手无法生成回答。

安装和升级脚本会生成独立的 `DT_CONFIG_KEY`。请备份升级后的 `secrets.env`，不要重新生成这个值。旧版数据库与服务凭据保持不变。应用回滚会保留密钥和设置表，旧版应用仍使用原环境配置。详见[运行配置](configuration.md#ai-服务热更新)。

### 统一配置文件

启动时脚本用 Docker Compose 的 `--env-file` 读取 `secrets.env`，按需传给对应服务。文件使用 `变量名='值'` 格式，无需手动 export。重复运行不会重新生成。不要用 `docker compose config` 输出完整配置。

| 变量 | 用途 |
| --- | --- |
| `DT_DB_USER`、`DT_DB_PASSWORD` | PostgreSQL 初始化和后端连接共用。已有数据卷时仅编辑文件不会修改数据库内的账号密码 |
| `DT_ACCESS`、`DT_SECRET` | MinIO 账号和密码，后端使用同一对值 |
| `DT_JWT` | 后端签名密钥，变更会使已签发的访问令牌失效 |
| `DT_ADMIN_USERNAME` | 首次创建系统管理员时使用的用户名。管理员密码不写入 `secrets.env` |
| `DT_CHAT_KEY`、`DT_DASH_KEY` | 分别用于 OpenAI 兼容和 DashScope 原生接口，只填所选接口 |
| `DT_EMBED_KEY` | 向量服务，继续由部署环境管理 |
| `DT_CONFIG_KEY` | 自动生成的 64 位十六进制密钥，作为 `DOCTRACE_CONFIG_KEY` 注入后端 |
| `DT_TRUSTED_AI_ORIGINS` | 可选，内网模型来源列表，用英文逗号分隔协议、主机及端口，例如 `http://model:8000` |
| `DT_VISION_KEY`、`DT_WEB_KEY` | 仅启用独立视觉服务或联网搜索时填写对应项 |

## 已有服务器升级

**已部署 Caddy 的服务器直接执行 `update`。** 脚本重建前端 Caddy 镜像和后端镜像，沿用域名、绑定端口和现有证书卷。无需执行 `migrate-caddy` 或重新运行 `enable-https`。

适用于通过本项目单机脚本部署、服务正在运行的服务器。推送仓库后，服务器不会自动更新。请使用原安装用户，确认安装目录、可用磁盘空间和备份位置，安排维护窗口。更新前请结束上传和长对话。

### 第一次升级旧安装

第一次升级到支持 AI 服务配置的版本时，旧版脚本即使支持 `update` 也会拒绝新增的 Compose 变量，请保留旧脚本并单独使用新版脚本。从新版源码根目录执行 `bash install.sh update`，或者在新版已发布到 GitHub 的 `master` 后，在服务器上下载并核对脚本。以下示例使用 root 默认目录。普通用户默认目录为 `$HOME/.local/share/doctrace`，自定义部署请换成原路径。

```bash
export DOCTRACE_HOME=/opt/doctrace
cd "$DOCTRACE_HOME" || exit 1
bash install.sh status
curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh -o update-doctrace.sh
less update-doctrace.sh
bash update-doctrace.sh backup
bash update-doctrace.sh update
bash install.sh version
```

逐条执行，下载或备份失败时先解决错误。请不要提前覆盖原来的 `install.sh`。更新成功后，脚本会把新管理命令一并安装到原目录。新旧版都使用同一个 `doctrace` Compose 项目，保留 `secrets.env`、访问地址、证书卷、数据库、文件和索引。较早的原版 Nginx 入口会随应用切换到 Caddy。

### 日常更新与回滚

```bash
cd /opt/doctrace
bash install.sh version
bash install.sh update
bash install.sh status
```

- `version` 显示交付文件内容摘要的前 12 位，旧版可能没有记录。安装目录的 `update` 下载 GitHub master，源码根目录的 `update` 使用该份源码。版本相同会跳过构建。
- `update` 检查 Compose、表结构文件和必要的数据库字段。在 `release-*` 目录备份旧源码、脚本、配置和 PostgreSQL 数据，同时给运行中的应用镜像保留本地标签。首次启用后台配置时，后端自动创建两张独立的 AI 配置与审计表，原业务表保持不变。若提示结构变化或配置不兼容，请先检查版本迁移说明，保留原部署。
- 构建期间原服务可用。切换前后端时有短暂停机，脚本会检查服务健康状态、首页和未登录 API。切换失败会尝试恢复原应用。升级成功后可选择补建管理员，非交互环境请稍后手动执行 `bash install.sh init-admin`。
- 升级后若业务验证失败，执行 `bash install.sh rollback`。该命令恢复上一次切换前的应用、镜像和管理脚本，继续使用当前配置和数据，不会导入旧数据库或删除升级后上传的文件。回滚到没有升级命令的旧版后，请重新使用新版脚本升级。
- `previous-release` 记录上一次切换的备份目录。验证完成前请保留该目录和本地镜像，避免运行镜像清理命令。每次切换都需要足够的磁盘空间保存备份。

### 手动备份

执行 `bash install.sh backup` 将临时停止入口、后端、MinIO 和 Elasticsearch，完成后重新启动并检查服务。停机时长取决于文件和索引大小。自动升级前的备份只包含应用、配置和数据库，需要保留原始文档副本时请单独运行此命令。

安装目录中的 `backup-*` 包含源码、脚本、`secrets.env`、PostgreSQL 自定义格式的 `database.dump`、MinIO 的 `objects.tar.gz`、检索卷的 `elastic.tar.gz` 和启用 HTTPS 时的 Caddy 卷归档。检索卷归档仅作离线副本，不能替代 Elasticsearch 快照。备份包含敏感信息，请加密保存到其他主机，并在隔离环境验证恢复。不要用 `down -v` 清理现有服务器。

## 仅迁移旧版 Nginx 入口

当前版本统一使用 Caddy，无需安装 Nginx。执行上面的 `update` 已包含旧入口迁移，检查通过后会清理已停用的 `web` 容器并保留回滚镜像。以下命令仅用于希望保留旧版应用源码、单独切换入口的服务器。

如果 `docker ps` 中还有 `doctrace-web-1`，请用原安装用户执行以下命令。已开启 HTTPS 的安装会沿用原域名或 IP、证书卷和续期配置。纯 HTTP 安装沿用原绑定地址和端口。

```bash
bash <(curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh) migrate-caddy
```

也可以在新版源码根目录执行 `bash install.sh migrate-caddy`。自定义安装路径时，请在命令前设置原来的 `DOCTRACE_HOME`。

脚本使用已安装的前端源码构建新镜像，在安装目录的 `before-caddy.*` 中备份旧入口配置。切换时网页可能短暂中断。脚本会检查首页和未登录 API 的响应，HTTPS 模式还会校验证书。检查通过后移除旧的 `web` 容器，切换失败时尝试恢复原入口。用 `bash /opt/doctrace/install.sh status` 可查看当前服务。

## HTTPS 签发条件

| 访问地址 | 安装选项 | 签发条件 |
| --- | --- | --- |
| 域名 | 3 公网 HTTPS | 能管理该域名的 DNS，将 A 记录指向服务器公网 IPv4。配置 AAAA 时，IPv6 也应能到达同一个入口 |
| 公网 IPv4 | 3 公网 HTTPS | 不需要域名。Let’s Encrypt 必须能通过该 IP 的 TCP 80 端口完成验证。证书有效期为 160 小时，由 Caddy 自动续期 |
| 内网 IPv4（如 `192.168.1.20`）或 `localhost` | 4 内网 HTTPS 测试 | Caddy 用本地 CA 签发。无需域名、公网 IP 或公网验证。浏览器所在设备须信任导出的 `local-ca.crt` |

公网模式先在云安全组和服务器防火墙放行 TCP 80 和 443，确保这两个端口由本安装的 Caddy 使用，并允许 Caddy 出站访问 Let’s Encrypt。HTTP 入口会跳转到 HTTPS。自动续期期间，请保留验证通路和 `caddy_data` 卷。两种 HTTPS 模式都只发布 80 和 443，登录刷新 Cookie 启用 `Secure`。参考 [Let’s Encrypt 验证方式](https://letsencrypt.org/docs/challenge-types/)、[IP 地址证书](https://letsencrypt.org/2026/01/15/6day-and-ip-general-availability)和 [Caddy 自动 HTTPS](https://caddyserver.com/docs/automatic-https)。

可以先在局域网部署并选 4，填 **浏览器能访问的虚拟机内网 IP**。安装完成后，从安装目录复制 `local-ca.crt` 到测试设备，将它导入系统或浏览器的受信任根证书，再打开安装器打印的 HTTPS 地址。只在受控的测试设备信任此证书。也可先用 `curl --cacert local-ca.crt https://192.168.1.20/` 验证，把示例 IP 换成实际地址。

若内网站点也需要浏览器公开信任，可以给自己控制的域名使用 DNS-01 验证。该方式需要通过 DNS 服务商 API 自动更新 TXT 记录，需要单独配置，以上安装选项使用公网直连验证或本地 CA。

### 为已有一键部署启用 HTTPS

用原安装用户在**新版源码根目录**运行：

```bash
bash install.sh enable-https
# 自定义安装目录时，使用原路径：
DOCTRACE_HOME=/srv/doctrace bash install.sh enable-https
```

选择公网证书或内网测试。脚本复用已安装的应用、凭据与数据卷，更新 Compose 入口并重建必要的容器。如果 80 或 443 已由云面板或其他代理使用，需先确认由哪个入口负责 HTTPS。

若公网签发未完成，检查 `bash /opt/doctrace/install.sh logs` 中的 Caddy 日志，并在修正 DNS 或端口后执行 `start`。要恢复原 HTTP 模式，在安装目录先执行 `bash install.sh stop`，从 `secrets.env` 中删除 `DT_HTTPS_HOST` 和 `DT_HTTPS_MODE` 两行，再执行 `bash install.sh start`。

## 从宿主机访问虚拟机

第一步直接回车会选择仅本机访问。此时安装器可以在虚拟机内通过健康检查，宿主机无法直接访问。要从 Windows 浏览器访问，请选 2，使用虚拟机网卡的 IPv4 地址和网页端口。Caddy 会将 `/api/` 请求转发到 `backend:8080`，无需另外映射后端端口。

已有安装可以通过以下命令检查绑定。若显示 `127.0.0.1` 且需要局域网访问，在可信网络中将 `secrets.env` 里的 `DT_BIND` 改为 `'0.0.0.0'`，保留原端口，然后运行启动命令。此设置会监听所有 IPv4 网卡。

```bash
cd /opt/doctrace
grep -E '^DT_(BIND|PORT)=' secrets.env
# 按需编辑 secrets.env 后应用配置
bash install.sh start
```

## 旧版 MinIO 拉取失败

[MinIO 社区版](https://github.com/minio/minio#source-only-distribution) 已改为源码分发，上游仓库已归档。新版在容器中按[官方发布标签](https://github.com/minio/minio/releases/tag/RELEASE.2025-10-15T17-29-55Z)编译，无需宿主机安装 Go。首次构建会增加时间和磁盘占用。生产使用前请评估归档项目的维护风险。

若旧版安装因拉取 `minio/minio` 失败，在**新版解压目录**执行 `bash install.sh repair-storage`。请使用原安装用户和原安装目录设置。命令备份原 Compose 文件，只替换已知的旧镜像行，复用原密钥文件和卷并重新启动。已有自定义镜像时不会自动替换。此命令针对首次部署失败，已有业务数据时请先备份并评估升级兼容性。

## 旧安装提示找不到 session-memory-update.st

初版压缩包中有些文件的修改时间为 1970 年。Maven 可能在打包成功的同时跳过提示词模板和 MyBatis 映射。新版 Linux 构建会在镜像内刷新资源时间并校验最终 JAR。旧安装需要更新实际构建目录下的 Dockerfile，单独替换解压目录不会更新已保存的源码。以下命令在新版源码根目录执行，示例使用 root 默认安装路径。

```bash
cp deploy/linux/backend.Dockerfile /opt/doctrace/app/DocTrace-backend/Dockerfile.linux
bash /opt/doctrace/install.sh start
```

## 管理及验收

以下命令使用 root 的默认安装目录。

```bash
cd /opt/doctrace
bash install.sh status
bash install.sh logs
bash install.sh stop
bash install.sh start
bash install.sh restart
```

- `logs` 持续跟踪日志，按 Ctrl+C 退出。`stop` 保留数据卷。对话、联网和视觉可在后台更新。更改向量服务或其他部署变量时，编辑 `secrets.env` 后运行 `bash install.sh start`，Compose 会按配置差异重建相关容器。不要随意修改数据库或存储密码。
- 重复安装复用保存的源码、配置和数据，不会自动拉取最新版。使用 `doctrace` 作为项目名，三个命名卷分别保存数据库、索引和原文件。首次初始化仅对空数据库卷导入 SQL。不要对有数据的部署执行 `down -v`。
- 安装器会验证首页和未登录时的 API 响应，不会主动调用付费模型。打开首页注册普通账号，建组后上传小型 Markdown 文档，等到「就绪」再提问并核对引用。没有默认管理员密码。
- 若搜索服务失败，检查 IK 下载日志和 `sysctl vm.max_map_count`。若页面能打开但上传失败，检查向量地址、Key、模型维度及存储服务。若问答失败，请核对对话服务的基础地址和模型名。
- 上传资料前确认模型供应商的数据处理要求。关闭视觉解析仍会向配置的服务发送向量化文本和问答上下文。

## 开发者自测

在仓库根目录运行 `bash deploy/linux/test-install.sh`。测试使用模拟 Docker、临时数据和虚拟密钥，覆盖安装、更新、备份、回滚和管理员初始化，不下载依赖。完整的镜像构建与服务联调需要真实 Linux Docker 环境。
