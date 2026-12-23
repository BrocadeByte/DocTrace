<div align="center">

<a href="README.md">简体中文</a> | <strong>English</strong>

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
    <source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/DocTrace-RAG_Knowledge_Base_Platform-4A90D9?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB3aWR0aD0iMjQiIGhlaWdodD0iMjQiIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0ibm9uZSI+PGNpcmNsZSBjeD0iMTIiIGN5PSIxMiIgcj0iOSIgc3Ryb2tlPSJ3aGl0ZSIgc3Ryb2tlLXdpZHRoPSIxLjUiLz48Y2lyY2xlIGN4PSIxMiIgY3k9IjEyIiByPSI0IiBzdHJva2U9IndoaXRlIiBzdHJva2Utd2lkdGg9IjEuNSIvPjwvc3ZnPg==&logoColor=white&labelColor=2a6cb6"/>
    <img src="https://img.shields.io/badge/DocTrace-RAG_Knowledge_Base_Platform-4A90D9?style=for-the-badge&logo=data:image/svg+xml;base64,PHN2ZyB3aWR0aD0iMjQiIGhlaWdodD0iMjQiIHZpZXdCb3g9IjAgMCAyNCAyNCIgZmlsbD0ibm9uZSI+PGNpcmNsZSBjeD0iMTIiIGN5PSIxMiIgcj0iOSIgc3Ryb2tlPSJ3aGl0ZSIgc3Ryb2tlLXdpZHRoPSIxLjUiLz48Y2lyY2xlIGN4PSIxMiIgY3k9IjEyIiByPSI0IiBzdHJva2U9IndoaXRlIiBzdHJva2Utd2lkdGg9IjEuNSIvPjwvc3ZnPg==&logoColor=white&labelColor=2a6cb6" alt="DocTrace"/>
  </picture>
</h1>

<p align="center">
  <strong>An enterprise-grade intelligent knowledge platform powered by RAG and AI Agent technology</strong>
</p>

<p align="center">
  Every answer should be traceable: document upload · intelligent parsing · hybrid retrieval · AI conversation · citation provenance
</p>

<p align="center">
  <a href="#why-choose-doctrace">Why DocTrace</a> ·
  <a href="#core-highlights">Core Highlights</a> ·
  <a href="#system-architecture">System Architecture</a> ·
  <a href="#feature-modules">Feature Modules</a> ·
  <a href="#technology-stack">Technology Stack</a> ·
  <a href="#quick-start">Quick Start</a> ·
  <a href="#api-overview">API Overview</a> ·
  <a href="#project-structure">Project Structure</a>
</p>

<br/>

---

## Why Choose DocTrace?

> **DocTrace** combines “document” and “trace”. Follow the citations in each answer back to the source documents to verify the evidence.

**DocTrace** is not another "ChatGPT wrapper". It is a ground-up **RAG (Retrieval-Augmented Generation) knowledge base platform** that deeply integrates enterprise private documents with large language models, addressing three core pain points in vertical LLM applications:

| Pain Point | DocTrace Solution |
|------|-----------------|
| **Hallucinated answers** | Hybrid retrieval + evidence evaluation + structured output ensure answers are grounded in real documents, with proactive refusal when the evidence is insufficient. |
| **Fragmented knowledge** | Automatic document parsing, chunking, vectorization, and indexing connect the full path from files to usable knowledge. |
| **Memoryless conversations** | ReactAgent plus three-level short-term memory compression supports context-aware multi-turn conversations. |

<br/>

## Core Highlights

<table>
<tr>
<td width="50%">

### End-to-End RAG Pipeline

DocTrace builds a complete **RAG pipeline** from document upload to AI answer generation:

```text
Document upload -> Intelligent parsing -> Text chunking
    ↓
Vector embedding (PGvector HNSW) + keyword indexing (Elasticsearch IK)
    ↓
User question -> Query planning (LLM) -> Hybrid retrieval (RRF fusion)
    ↓
Evidence evaluation (four sufficiency levels) -> LLM generation -> citation provenance
```

It is **not a simple "search + GPT wrapper"**. DocTrace implements key stages such as query planning, RRF fusion ranking, and four-level evidence evaluation.

</td>
<td width="50%">

### AI Agent Conversation Engine

Built on the **Spring AI Alibaba ReactAgent** graph execution engine, DocTrace supports:

- **Dual-mode switching**: switch between regular chat (`CHAT`) and knowledge base retrieval (`KB_SEARCH`) in the same session. Once an administrator enables web access, regular chat can search and read public pages as needed. Both modes support `askUser` for clarification. Knowledge base mode only searches group documents.
- **Tool orchestration**: the Agent decides whether to call retrieval tools, with at most one retrieval call per turn to avoid waste.
- **SSE streaming output**: model responses are streamed token by token to the frontend for a zero-wait experience.
- **Short-term memory**: three-level progressive compression (session memory -> compact summary -> runtime truncation) keeps long conversations usable within limited context windows.

</td>
</tr>
<tr>
<td width="50%">

### Hybrid Retrieval Architecture

**Vector semantic retrieval + keyword full-text retrieval** run in parallel, then RRF (Reciprocal Rank Fusion) merges and ranks the results:

- **Semantic matching**: PGvector + HNSW index + `COSINE_DISTANCE` capture semantic similarity.
- **Exact matching**: Elasticsearch + IK Chinese analyzer + BM25 accurately match domain terms.
- **Evidence enhancement**: cluster aggregation and neighbor-window expansion add context and reduce chunk fragmentation.

</td>
<td width="50%">

### Enterprise-Grade Security

- **System and group roles**. Administrators manage accounts and usage. Regular users can own one group and join another as members.
- **JWT dual-token flow**: Access Token (15 min) + Refresh Token (`httpOnly` Cookie + database rotation).
- **BCrypt password hashing** with forced password changes.
- **Group data isolation**: both vector retrieval and Elasticsearch retrieval apply `groupId` filters to prevent cross-group data leakage.
- **AOP operation logs**: critical operations are tracked end to end.

</td>
</tr>
</table>

<br/>

## System Architecture

```mermaid
graph TB
    subgraph Frontend
        A[Vue 3 SPA<br/>Element Plus + Pinia]
    end

    subgraph Gateway
        B[JWT authentication filter<br/>Access Token + Refresh Token]
    end

    subgraph Business Services
        C[Authentication and authorization<br/>Registration/login/token management]
        D[Group collaboration<br/>Create/invite/approve/member management]
        E[Document management<br/>Chunked upload/preview/download/soft delete]
        F[ETL pipeline<br/>Parse/clean/chunk/vectorize/index]
        G[Knowledge Q&A<br/>Query planning/hybrid retrieval/evidence evaluation/answer generation]
        H[AI assistant<br/>ReactAgent/session management/short-term memory/SSE streaming]
    end

    subgraph Data and Retrieval Engines
        I[(PostgreSQL<br/>+ pgvector<br/>HNSW vector index)]
        J[(Elasticsearch<br/>+ IK analyzer<br/>keyword retrieval)]
        K[(MinIO<br/>object storage<br/>document persistence)]
    end

    subgraph AI Model Layer
        L[DashScope<br/>Qwen Chat]
        M[DashScope<br/>text-embedding-v3]
    end

    A --> B
    B --> C & D & E & F & G & H
    E --> K
    F --> I & J & K
    G --> I & J & L
    H --> G & L
    E -.->|Triggered asynchronously by Spring Event| F
```

<br/>

## Feature Modules

### User Authentication and Group Collaboration

- User registration/login, JWT dual-token authentication, and role permissions (Admin / regular user).
- Create knowledge-base groups, invite members through invite codes, and handle join requests with approval workflows.
- Three group roles: Owner / Manager / Member, with fine-grained permission control.

### Full Document Lifecycle Management

- **Chunked upload protocol**: three stages (`init -> chunk upload -> complete`) with resumable upload and instant-upload detection via SHA-256.
- **Multi-format parsing**: PDF / DOCX / MD / TXT with automatic encoding detection.
- **Asynchronous ETL pipeline**: Spring Event + `@Async` + `@Retryable`, with seven fully automated processing steps.
- **Object storage**: MinIO S3-compatible storage, enabled on demand through `@ConditionalOnProperty`.

### Knowledge Base Q&A (RAG Q&A)

- **LLM query planning**: automatically chooses `DIRECT`, `REWRITE`, or `DECOMPOSE`, with up to three parallel retrieval queries.
- **RRF dual-channel fusion**: unifies vector and keyword results, with cluster aggregation and neighbor-window expansion.
- **Four-level evidence evaluation**: `NONE -> WEAK -> PARTIAL -> SUFFICIENT`; the system refuses to answer when evidence is insufficient.
- **Citation provenance**: each answer includes cited chunks, source documents, and relevance scores.

### AI Assistant

- **ReactAgent graph execution engine**: a complete "think -> tool call -> generate response" flow.
- **CHAT / KB_SEARCH dual modes**: regular chat with on-demand web tools or knowledge base retrieval, switchable within one session.
- **BEFORE_MODEL hook**: automatically injects context before model calls (`compact summary -> session memory -> recent messages`).
- **Three-level short-term memory compression**:
  - L1 session memory: incremental LLM summaries that preserve key facts and decisions.
  - L2 compact summary: condensed historical context that removes redundant details.
  - L3 runtime truncation: the final safeguard when tokens exceed 50,000.
- **SSE streaming output**: delta deduplication plus `AGENT_MODEL_FINISHED` fallback.

<br/>

## Technology Stack

### Backend Core

| Layer | Technology | Version | Description |
|------|------|------|------|
| Language | **Java** | 21 | Records, virtual threads, pattern matching |
| Framework | **Spring Boot** | 3.5.0 | Spring MVC, Jakarta EE 9+ |
| ORM | **MyBatis-Plus** | 3.5.15 | Lambda type-safe queries |
| Database | **PostgreSQL + pgvector** | 16+ | HNSW vector index, `COSINE_DISTANCE` |
| Search Engine | **Elasticsearch** | 8.x | IK Chinese analyzer, direct JDK HttpClient integration |
| Object Storage | **MinIO** | latest | S3-compatible storage, `composeObject` for chunk merging |
| AI Chat | **Spring AI Alibaba** | 1.1.2.0 | Native DashScope integration (Qwen) |
| AI Agent | **Spring AI Alibaba Agent** | 1.1.2.0 | ReactAgent graph execution engine |
| AI Embedding | **Spring AI** | 1.1.2 | OpenAI-compatible mode, 512-dimensional vectors |
| Authentication | **JJWT** | 0.12.6 | HMAC-SHA256 JWT issuing and parsing |
| Password Hashing | **Spring Security Crypto** | - | BCrypt adaptive hashing |
| Document Parsing | **Apache PDFBox / POI** | 2.0.31 / 5.2.5 | PDF + DOCX text extraction |
| Retry Framework | **Spring Retry** | - | Declarative retry with `@Retryable` + `@Recover` |
| API Docs | **Knife4j + SpringDoc** | 4.5.0 | Enhanced `/doc.html` UI and online debugging |

### Frontend Core

| Layer | Technology | Version |
|------|------|------|
| Language | **TypeScript** | 6.0 |
| Framework | **Vue 3** (Composition API) | 3.5 |
| Build Tool | **Vite** | 8.0 |
| Routing | **Vue Router** | 5.0 |
| State Management | **Pinia** | 3.0 |
| UI Components | **Element Plus** | 2.14 |
| HTTP Client | **Axios** | 1.16 |
| Markdown | **marked** | 18.0 |

### Infrastructure

| Component | Purpose |
|------|------|
| **PostgreSQL + pgvector** | Relational primary storage + HNSW vector index (512 dimensions, `COSINE_DISTANCE`) |
| **Elasticsearch 8.x** | IK Chinese analyzer + BM25 keyword retrieval + two-stage bool/rescore scoring |
| **MinIO** | S3-compatible object storage, chunk merging with `composeObject`, conditional assembly |
| **DashScope** | Qwen Chat model + text-embedding-v3 embedding model |

<br/>

## Quick Start

**Linux installation.** For a personal trial, start with 2 CPU cores, 4 GB of RAM and 20 GB of free disk space. Start [Docker Engine](https://docs.docker.com/engine/install/) and install the [Docker Compose v2 plugin](https://docs.docker.com/compose/install/linux/). The host needs internet access, Bash, curl, OpenSSL, tar and flock. The installer builds the application and starts its database, search and storage services in containers.

For a fresh installation, run the [installer](install.sh) in Bash. Caddy serves the frontend, proxies API requests and manages HTTPS certificates. For an existing server, see [Upgrades and rollback](#upgrades-and-rollback).

```bash
bash <(curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh)
```

Enter the endpoint, model and API key for **512-dimensional embeddings**. Option 3 in step 2 defers chat, vision and web search setup until after installation. Press Enter to generate database and MinIO credentials and a JWT signing key.

System administrators can use **AI 服务** to change the chat provider, URL, API key, model, temperature, web search and extraction endpoints, vision settings and CNY prices per 1,000 tokens. Changes apply to new requests and document parsing jobs. Historical costs stay unchanged. Testing and saving enabled services can incur charges. Embedding configuration stays in the deployment environment.

The single backend instance persists encrypted overrides in PostgreSQL. Keep a protected backup of the generated `DT_CONFIG_KEY` from `secrets.env`. Restore it with the database. See [runtime configuration](docs/configuration.md#ai-服务热更新).

On a fresh Linux installation, step 7 creates the system administrator. Accept `admin` or choose a username, then set a password or press Enter to generate one. Save the generated password immediately. It appears only once. Sign in from the home page to manage users. Reinstalling or restarting leaves existing accounts unchanged.

| Browser location | First prompt | Default URL |
| --- | --- | --- |
| On the Linux host | `1` or Enter | http://127.0.0.1:18081 |
| On the host computer of a Linux VM | `2` for LAN access | `http://<VM-IP>:18081` |
| Public cloud server | `3` for HTTPS with automatic issuance and renewal | `https://<domain>` or `https://<public-IPv4>` |
| Private network HTTPS testing | `4` for HTTPS with a local CA | `https://<private-IPv4>` or `https://localhost` |

Once DocTrace is ready, open the page and register an account. Use your chosen port if you changed the default. Option 2 listens on all IPv4 interfaces over HTTP. Use it only on a trusted network.

### Upgrades and rollback

Existing Caddy deployments keep their hostname, certificate volumes, settings and data. No proxy migration is needed. Use the original installation account and directory. The example uses the root default. For a regular user, the default is `$HOME/.local/share/doctrace`.

For the first upgrade to runtime AI settings, download and review the new installer separately. Older installers with an `update` command may reject the added Compose variables. Run these commands one at a time and stop if a step fails.

```bash
cd /opt/doctrace || exit 1
bash install.sh status
curl -fsSL https://raw.githubusercontent.com/BrocadeByte/DocTrace/master/install.sh -o update-doctrace.sh
less update-doctrace.sh
bash update-doctrace.sh backup && bash update-doctrace.sh update
bash install.sh version
```

For subsequent releases, run `bash install.sh update` in the installation directory. The script backs up application files, configuration and PostgreSQL before building. Switching services briefly interrupts access. If health checks fail, the script attempts to restore the previous application.

Use `bash install.sh backup` in a maintenance window for a separate backup that includes uploaded files and certificate volumes. Use `bash install.sh rollback` to restore the previous application and script while keeping current data. Run `bash install.sh init-admin` to create a missing administrator. Existing accounts keep their passwords.

[Linux installation guide (Chinese)](docs/linux-install.md) · [Local development](docs/local-development.en.md)

## API Overview

### Authentication · `/api/auth`

| Method | Path | Description |
|------|------|------|
| POST | `/api/auth/register` | Register a user |
| POST | `/api/auth/login` | Log in and return Access + Refresh Token |
| POST | `/api/auth/refresh` | Refresh token using the Refresh Token in the cookie |
| POST | `/api/auth/logout` | Log out and clear the Refresh Token |
| GET | `/api/auth/me` | Get current user information |

### Group Collaboration · `/api/groups`

| Method | Path | Description |
|------|------|------|
| POST | `/api/groups` | Create a group |
| GET | `/api/groups` | Query visible groups |
| POST | `/api/groups/{id}/invitations` | Create an invitation |
| POST | `/api/groups/{id}/join-request` | Request to join |
| POST | `/api/groups/invitations/{id}/accept` | Accept an invitation |
| DELETE | `/api/groups/{id}/members/{userId}` | Remove a member |

### Document Management · `/api/documents`

| Method | Path | Description |
|------|------|------|
| POST | `/api/documents/upload/init` | Initialize chunked upload with instant/resume detection |
| POST | `/api/documents/upload/chunks` | Upload a chunk |
| POST | `/api/documents/upload/{id}/complete` | Complete upload and trigger ETL |
| POST | `/api/documents/upload` | Upload a small file directly (<=10 MB) |
| GET | `/api/documents` | List documents with multiple filters |
| GET | `/api/documents/{id}/preview` | Preview a document |
| GET | `/api/documents/{id}/download` | Download a document |
| DELETE | `/api/documents/{id}` | Soft-delete a document |

### Knowledge Base Q&A · `/api/qa`

| Method | Path | Description |
|------|------|------|
| POST | `/api/qa/ask` | Submit a question and receive an AI answer with citations |

<details>
<summary><b>Request/Response Example</b></summary>

**Request**:

```json
{
    "groupId": 1,
    "question": "What is the document upload flow? How can I retry after an upload failure?"
}
```

**Response**:

```json
{
    "answered": true,
    "answer": "The document upload flow has three stages: initialization, chunk upload, and final merge. First, call /upload/init to initialize the session...",
    "citations": [
        {
            "documentId": 1,
            "chunkId": 15,
            "fileName": "DocTrace User Manual.pdf",
            "score": 0.97
        }
    ]
}
```
</details>

### AI Assistant · `/api/assistant`

| Method | Path | Description |
|------|------|------|
| POST | `/api/assistant/sessions` | Create a new session |
| GET | `/api/assistant/sessions` | List sessions |
| PATCH | `/api/assistant/sessions/{id}` | Rename a session |
| DELETE | `/api/assistant/sessions/{id}` | Delete a session |
| POST | `/api/assistant/chat` | Synchronous chat (`CHAT` / `KB_SEARCH`) |
| POST | `/api/assistant/chat/stream` | Streaming chat over SSE |
| GET | `/api/assistant/sessions/{id}/context` | Get session context, including summaries |

<br/>

## Project Structure

```text
DocTrace/
├── DocTrace-backend/                          # Spring Boot backend
│   └── src/main/java/com/doctrace/rag/
│       ├── auth/                           # Authentication and authorization (JWT dual tokens)
│       ├── user/                           # User management
│       ├── group/                          # Group collaboration (invitations/approval/roles)
│       ├── document/                       # Document management (chunked upload/preview/download)
│       ├── ingestion/                      # ETL pipeline (parse/chunk/vectorize/index)
│       │   └── service/pipeline/
│       │       ├── reader/                 #   Document readers
│       │       ├── parser/                 #   Multi-format parsers (PDF/DOCX/MD/TXT)
│       │       └── transformer/            #   Text cleaning + structure-aware chunking
│       ├── qa/                             # Knowledge Q&A (query planning/RRF fusion/evidence evaluation)
│       │   └── rag/                        #   Hybrid retrieval engine
│       ├── assistant/                      # AI assistant (ReactAgent/short-term memory/SSE streaming)
│       │   ├── agent/                      #   Agent factory + knowledge base retrieval tools
│       │   ├── memory/                     #   Three-level short-term memory compression
│       │   └── service/                    #   Conversation orchestration + session management
│       └── engine/                         # Infrastructure (ES/PGvector/MinIO)
│
├── DocTrace-frontend/                         # Vue 3 frontend
│   └── src/
│       ├── api/                            # Backend API wrappers
│       ├── views/                          # Page components
│       │   ├── HomeView.vue                #   Product home page
│       │   ├── documents/                  #   Document management
│       │   ├── qa/                         #   Knowledge Q&A
│       │   ├── assistant/                  #   AI assistant
│       │   ├── groups/                     #   Collaboration groups
│       │   └── admin/                      #   User management
│       ├── stores/                         # Pinia stores
│       └── components/                     # Shared components
│
├── docs/                                   # Project documentation
│   ├── V1.0-项目文档.md                    #   User authentication + group management
│   ├── V2.0-项目文档.md                    #   Document upload + ETL pipeline
│   ├── V3.0-项目文档.md                    #   Knowledge Q&A (RAG)
│   └── V4.0-项目文档.md                    #   AI Assistant Agent + streaming chat
│
└── sql/
    └── schema.sql                          # Database schema DDL
```

<br/>

## Version Evolution

DocTrace follows a **progressive iteration** development model, with each version focusing on one core theme:

| Version | Theme | Core Deliverables |
|------|------|---------|
| **V1.0** | Infrastructure | User authentication (JWT dual tokens), group collaboration (invitation/approval/roles), project skeleton |
| **V2.0** | Document Engine | Chunked upload (resume/instant upload), ETL pipeline, dual-channel retrieval (vector + keyword) |
| **V3.0** | RAG Q&A | Query planning (LLM), RRF fusion ranking, four-level evidence evaluation, citation provenance |
| **V4.0** | AI Agent | ReactAgent graph engine, CHAT/KB_SEARCH dual modes, three-level short-term memory compression, SSE streaming |

> For configuration and usage guides, see the [`docs/`](docs/) directory.

<br/>

## Contributing

Issues and Pull Requests are welcome.

Before submitting a PR, please make sure:

- The code compiles successfully (`./mvnw clean compile`).
- The existing code style and naming conventions are followed.
- New features include appropriate JavaDoc or comments.

<br/>

## License

This project is licensed under the MIT License.

<br/>

---

<p align="center">
  <sub>Made with love by the DocTrace team · Every answer should be traceable</sub>
</p>
