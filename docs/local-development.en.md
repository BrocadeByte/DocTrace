# Local development

Run these commands from the repository root in Bash. For a single Linux installation, use the [interactive installer](../README_EN.md#quick-start) instead.

## 1. Start the supporting services

Use JDK 21, Node.js 20.19.x or 22.12+, npm and Docker Compose v2. Prepare the model endpoints and API keys for chat and 512-dimensional embeddings.

```bash
cd DocTrace-backend/deploy
cp -n env/server-a.env.example .env.server-a
```

Set `POSTGRES_USER`, `POSTGRES_PASSWORD`, `MINIO_ROOT_USER` and `MINIO_ROOT_PASSWORD` in the private `.env.server-a` file. Keep the default database name and ports for this example. The Compose stack builds MinIO and Elasticsearch with IK. Restrict access to the exposed ports.

```bash
docker compose --env-file .env.server-a -f server-a.compose.yml up -d --build postgres elasticsearch minio
docker compose --env-file .env.server-a -f server-a.compose.yml ps
cd ../..
```

Once PostgreSQL is ready, run the schema script once on an empty database.

```bash
docker compose --env-file DocTrace-backend/deploy/.env.server-a -f DocTrace-backend/deploy/server-a.compose.yml exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < sql/schema.sql
```

## 2. Configure Environment

For local development, copy `DocTrace-backend/src/main/resources/application-local.yml.example` to `application-local.yml` in the same directory. Keep keys in environment variables. For deployment, select `dev` and follow the [configuration guide](configuration.md).

## 3. Start Backend

```bash
# Set JDK 21
export JAVA_HOME="/path/to/jdk-21"

cd DocTrace-backend

# Compile
./mvnw clean compile

# Start. The default profile is local, and the default port is 8080.
./mvnw spring-boot:run

# API docs: http://localhost:8080/doc.html
```

## 4. Start Frontend

```bash
cd DocTrace-frontend

npm ci
npm run dev

# Visit: http://localhost:5173
```

## Administrator

With the dev profile, set `ARGUS_RAG_DEV_ADMIN_PASSWORD` to explicitly create a missing administrator. No default password is provided. Existing accounts are left unchanged.
