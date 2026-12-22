FROM node:22-bookworm-slim AS build
WORKDIR /source
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM caddy:2.11-alpine
COPY --from=build /source/dist/ /srv/
COPY Caddyfile /etc/caddy/Caddyfile
