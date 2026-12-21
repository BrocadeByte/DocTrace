# 本地开发指南

以下示例使用 Bash、Docker Compose 和本地开发环境 `local`。在仓库根目录执行命令。已有中间件时可跳过第一步，按实际地址设置连接参数。

| 组件 | 要求 |
| --- | --- |
| 后端 | JDK 21，仓库提供 Maven Wrapper |
| 前端 | Node.js 20.19 至 20.x，或 22.12 及以上，npm |
| 存储与检索 | PostgreSQL 16 + pgvector、Elasticsearch 8.x + 匹配版本的 IK 插件、MinIO |
| 模型 | 本地模板使用 OpenAI 兼容的对话和向量接口。向量服务需要支持输出 512 维向量 |

## 1️⃣ 启动基础服务

```bash
cd DocTrace-backend/deploy
cp -n env/server-a.env.example .env.server-a
```

在私有文件 `.env.server-a` 中填写 `POSTGRES_USER`、`POSTGRES_PASSWORD`、`MINIO_ROOT_USER` 和 `MINIO_ROOT_PASSWORD`。下方命令沿用模板中的数据库名和端口。MinIO 由 Docker 按固定版本编译，首次构建需要访问 GitHub 和 Go 模块代理。

```bash
docker compose --env-file .env.server-a -f server-a.compose.yml up -d --build postgres elasticsearch minio
docker compose --env-file .env.server-a -f server-a.compose.yml ps
cd ../..
```

等待服务就绪。示例关闭了 Elasticsearch 认证，请限制端口访问范围，不要直接暴露到公网。

## 2️⃣ 初始化数据库

首次创建空库时执行一次。下面使用容器内的 `psql`，数据库名和用户来自容器自身的环境变量。

```bash
docker compose --env-file DocTrace-backend/deploy/.env.server-a \
  -f DocTrace-backend/deploy/server-a.compose.yml \
  exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
  < sql/schema.sql
```

[建表脚本](../sql/schema.sql) 已包含文档、向量、会话和检查点相关表。向量列为 `VECTOR(512)`，更换向量模型时请核对维度。已有数据时还需考虑重新生成文档向量。

## 3️⃣ 配置后端

```bash
cd DocTrace-backend
cp -n src/main/resources/application-local.yml.example src/main/resources/application-local.yml
```

在当前终端中设置下面的变量，或在 IDE 的运行配置中提供。脚本里的 `read -s` 会隐藏输入。若使用其他地址或端口，请同步修改对应设置。

```bash
# Compose 将 PostgreSQL 映射到宿主机 5433，直接运行 PostgreSQL 时常用 5432。
export DB_URL='jdbc:postgresql://localhost:5433/argus_rag'
read -rp '数据库用户：' DB_USERNAME
read -rsp '数据库密码：' DB_PASSWORD && echo
read -rsp 'MinIO Access Key：' DOCTRACE_MINIO_ACCESS_KEY && echo
read -rsp 'MinIO Secret Key：' DOCTRACE_MINIO_SECRET_KEY && echo
read -rsp 'JWT 签名密钥（至少 32 字节）：' DOCTRACE_JWT_SECRET && echo
export DB_USERNAME DB_PASSWORD DOCTRACE_MINIO_ACCESS_KEY DOCTRACE_MINIO_SECRET_KEY DOCTRACE_JWT_SECRET

read -rp '对话服务基础 URL：' CHAT_BASE_URL
read -rp '对话模型名：' CHAT_MODEL
read -rsp '对话 API Key：' DOCTRACE_CHAT_API_KEY && echo
read -rp '向量服务基础 URL：' EMBEDDING_BASE_URL
read -rp '向量模型名：' EMBEDDING_MODEL
read -rsp '向量 API Key：' DOCTRACE_EMBEDDING_API_KEY && echo
export CHAT_BASE_URL CHAT_MODEL DOCTRACE_CHAT_API_KEY
export EMBEDDING_BASE_URL EMBEDDING_MODEL DOCTRACE_EMBEDDING_API_KEY
```

- 本地配置文件和 `.env.server-a` 均由 Git 忽略。请勿将密钥写进示例文件或 `VITE_*` 变量。
- MinIO 默认使用 `argus-rag-documents` 桶。应用凭据需要具备该桶的读写权限，桶不存在时还需要创建权限。
- 默认向量请求路径为 `/v1/embeddings`。如果基础 URL 已经包含 `/v1`，请相应调整 `EMBEDDING_PATH`，避免重复拼接。
- 外部部署使用 `SPRING_PROFILES_ACTIVE=dev`。两种环境的变量名有差异，请对照[配置清单](configuration.md)和[部署模板](../DocTrace-backend/deploy/env/server-b.env.example)。发布 JAR 不包含私有的 `application-local.yml`。

## 4️⃣ 启动前后端

在刚才配置好环境变量的后端终端执行以下命令。

```bash
./mvnw spring-boot:run
```

Windows PowerShell 可使用 `.\mvnw.cmd spring-boot:run`。启动成功后，访问[后端健康检查](http://localhost:8080/actuator/health)，确认状态为 `UP`。

另开一个终端，从仓库根目录启动前端。

```bash
cd DocTrace-frontend
npm ci
npm run dev
```

打开 [http://localhost:5173](http://localhost:5173)，从首页注册普通用户，按[示例](../README.md#example)验证文档入库和问答。前端开发服务器默认把 `/api` 转发到 `http://127.0.0.1:8080`，更换后端端口时请设置 `VITE_DEV_PROXY_TARGET`。
