#!/usr/bin/env bash
# 本地模拟测试，不运行 Docker、不访问网络，不使用本机凭据。
set -eu
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
exec 8>&2
trap 'if (( $? )); then echo "Failure at line $LINENO" >&8; tail -n 5 "$tmp/err" >&8; fi; rm -rf -- "$tmp"' EXIT
export DOCTRACE_HOME="$tmp/demo"
mkdir -p "$DOCTRACE_HOME"
cp install.sh "$tmp/install.sh"
run() (
  source ./install.sh "$1"
  # Git Bash 下也能测试非特权流程，生产入口仍从 /dev/tty 读取。
  open_terminal() { exec 3<&0; }
  interactive_terminal() { [[ ${interactive:-1} == 1 ]]; }
  show_admin_password() { printf '%s' "$2" > "$tmp/tty-password"; }
  uname() { echo Linux; }
  # 模拟 Docker 网桥排在虚拟机网卡之前，避免将网桥地址提示给宿主机。
  ip() {
    echo '2: docker0 inet 172.17.0.1/16 scope global docker0'
    echo '3: ens33 inet 192.0.2.15/24 scope global ens33'
  }
  stat() { if [[ $3 == */secrets.env ]]; then echo 600; else echo 700; fi; }
  flock() { :; }
  ss() { if [[ ${https_busy:-0} == 1 && $* == *':443' ]]; then echo occupied; fi; }
  docker() {
    printf '%s\n' "$*" >> "$tmp/docker-calls"
    if [[ $* == *'compose.https.yaml'* ]]; then printf '%s\n' "$*" >> "$tmp/https-compose"; fi
    case "$*" in
      'compose up --help') echo --wait-timeout ;;
      'volume inspect '*) return 1 ;;
      'volume ls '*) if [[ ${busy:-0} == 1 ]]; then echo doctrace_postgres; fi ;;
      *' ps -q '*|*' ps -aq '*) echo "container-${!#}" ;;
      'inspect -f '*working_dir*) echo "${mock_folder:-$app}" ;;
      'inspect -f '*) echo "image-${!#}" ;;
      *' exec -T db sh '*pg_dump*) echo PGDMP ;;
      *' exec -T db pg_restore --file=/dev/null')
        [[ ${dump_fail:-0} == 0 ]] || return 1
        grep -q PGDMP ;;
      'run --rm --network none --volumes-from '*)
        [[ ${archive_fail:-0} == 0 ]] || return 1
        tar -czf - -C "$tmp" install.sh ;;
      *' build backend caddy')
        grep -q 'doctrace-backend:candidate' "$work/build.yaml" || return 1
        [[ ${build_fail:-0} == 0 ]] || return 1 ;;
      *' up -d --no-build --pull never '*)
        if [[ ${cutover_fail:-0} == 1 && ! -f $tmp/failed-once ]]; then
          touch "$tmp/failed-once"; return 1
        fi ;;
      *' build caddy') if [[ ${build_fail:-0} == 1 ]]; then return 1; fi ;;
      *' up -d --no-build --wait '*) if [[ ${switch_fail:-0} == 1 ]]; then return 1; fi ;;
      *' up -d '*) if [[ ${fail:-0} == 1 ]]; then return 1; fi ;;
      *' exec -T caddy cat '*) echo 'mock local root CA' ;;
      *' exec -T db sh '*)
        local query
        query=$(cat)
        case "$query" in
          'SELECT username, system_role,'*) return 0 ;;
          'SELECT EXISTS (SELECT 1 FROM users WHERE system_role'*) echo "${has_admin:-t}" ;;
          'SELECT EXISTS (SELECT 1 FROM users WHERE username'*)
            if [[ $query == *"username = 'taken'"* ]]; then echo t; else echo f; fi ;;
          *) [[ $query == *"username = '${expected_user:-admin}' AND system_role = 'ADMIN'"* ]] || return 1
            echo "${admin_result:-READY}" ;;
        esac ;;
    esac
  }
  curl() {
    if [[ $* == *'https://192.168.1.20/'* ]]; then
      [[ $* == *'--cacert '* && $* == *'--connect-to 192.168.1.20:443:127.0.0.1:443'* ]] || return 1
    fi
    case "$*" in
      *'/api/auth/me') echo 401 ;;
      *'--noproxy '*) echo '<div id="app"></div>' ;;
      *) exit 2 ;;
    esac
  }
  main "$@"
)
# 让子进程真实执行 set -e，检查失败状态。
reject() {
  set +e
  { run "${1:-install}"; } >"$tmp/err" 2>&1
  code=$?
  set -e
  [[ $code -ne 0 ]]
}
busy=1 reject </dev/null
grep -q '数据卷' "$tmp/err"
reject <<< $'1\n\n1\nhttps://example.org\nmodel'
[[ ! -f $DOCTRACE_HOME/secrets.env ]]
inputs=$'2\n99999\n18089\n1\nhttps://chat.example.org/v1/\nexample-model\ntest-$#-abc\nhttps://embed.example.org/v1\n\n\nembed-example\n3\nhttps://vision.example.org/v1\nvision-model\nvision-example\n2\nsearch-example\n\n\n\n\n'
inputs+=$'\n\n'
run install <<< "$inputs"$'\n2' >"$tmp/cancel" 2>&1
[[ ! -e $DOCTRACE_HOME/secrets.env ]]
fail=1 reject <<< "$inputs"$'\n1'
grep -q '部署未完成' "$tmp/err"
cfgfile="$DOCTRACE_HOME/secrets.env"
admin_file="$DOCTRACE_HOME/app/admin-init/password"
grep -Fxq "DT_ADMIN_USERNAME='admin'" "$cfgfile"
grep -Eq '^A1[0-9a-f]{48}$' "$admin_file"
cmp "$admin_file" "$tmp/tty-password"
if grep -Fq -f "$admin_file" "$cfgfile" "$tmp/err" "$tmp/docker-calls"; then exit 1; fi
grep -Fq './admin-init:/run/doctrace-admin:ro' "$DOCTRACE_HOME/app/compose.yaml"
grep -Fq 'ARGUS_RAG_DEV_ADMIN_PASSWORD_FILE: /run/doctrace-admin/password' "$DOCTRACE_HOME/app/compose.yaml"
grep -Eq "^DT_DB_USER='dt_[0-9a-f]{16}'$" "$cfgfile"
grep -Eq "^DT_ACCESS='[0-9a-f]{20}'$" "$cfgfile"
grep -Eq "^DT_CONFIG_KEY='[0-9a-f]{64}'$" "$cfgfile"
grep -Eq "^DT_JWT='[0-9a-f]{64}'$" "$cfgfile"
for name in DT_DB_PASSWORD DT_SECRET; do
  grep -Eq "^$name='[0-9a-f]{48}'$" "$cfgfile"
done
grep -Fq "DT_CHAT_URL='https://chat.example.org'" "$cfgfile"
grep -Fq "DT_CHAT_KEY='test-\$#-abc'" "$cfgfile"
grep -Fq "DT_EMBED_URL='https://embed.example.org'" "$cfgfile"
grep -q "DT_VISION_ENABLED='true'" "$cfgfile"
grep -q "DT_WEB_ENABLED='true'" "$cfgfile"
grep -q "DT_PORT='18089'" "$cfgfile"
[[ -z $(find "$DOCTRACE_HOME/app" -name 'application-local.*' -o -name '.env*') ]]
[[ -f "$DOCTRACE_HOME/app/sql/schema.sql" && ! -e "$DOCTRACE_HOME/app/DocTrace-frontend/nginx.conf" ]]
cmp deploy/linux/Caddyfile "$DOCTRACE_HOME/app/DocTrace-frontend/Caddyfile"
grep -Fq 'FROM caddy:' "$DOCTRACE_HOME/app/DocTrace-frontend/Dockerfile.linux"
cp "$cfgfile" "$tmp/before"
admin_result=MISSING reject </dev/null
grep -q '未找到指定管理员' "$tmp/err"
cmp "$admin_file" "$tmp/tty-password"
run install </dev/null >"$tmp/retry" 2>&1
[[ ! -e $admin_file ]]
grep -q '系统管理员 admin 已就绪' "$tmp/retry"
run restart </dev/null >"$tmp/restart" 2>&1
[[ $(grep -c ' exec -T db sh ' "$tmp/docker-calls") == 2 ]]
[[ ! -e $admin_file ]]
cmp "$tmp/before" "$cfgfile"
grep -q '已就绪' "$tmp/retry"
grep -Fq 'http://192.0.2.15:18089' "$tmp/retry"
if grep -Fq 'http://172.17.0.1' "$tmp/retry"; then exit 1; fi
if grep -Fq 'test-$#-abc' "$tmp/err"; then exit 1; fi
run version >"$tmp/ver"
grep -Eq '^DocTrace [a-f0-9]{12}$' "$tmp/ver"
mock_folder="$tmp" reject update
grep -q '其他目录' "$tmp/err"
run update </dev/null >"$tmp/unchanged"
grep -q '跳过构建' "$tmp/unchanged"
[[ ! -e $DOCTRACE_HOME/previous-release ]]
run init-admin </dev/null >"$tmp/already" 2>&1
grep -q '管理员已存在' "$tmp/already"
has_admin=f expected_user=ops_2 run init-admin <<< $'taken\nops_2\n' >"$tmp/init" 2>&1
grep -q '用户名或邮箱已占用' "$tmp/init"
grep -q '系统管理员 ops_2 已就绪' "$tmp/init"
[[ $(grep -c '^DT_ADMIN_USERNAME=' "$cfgfile") == 1 && ! -e $admin_file ]]
cp "$tmp/before" "$cfgfile"
echo 'PASS: version, installation identity, same version and init-admin'
# 首次安装、旧包迁移和重复修复均不得依赖本机缓存的 MinIO 镜像。
recipe="$DOCTRACE_HOME/app/DocTrace-backend/deploy/images/minio/Dockerfile"
file="$DOCTRACE_HOME/app/compose.yaml"
cmp "$recipe" DocTrace-backend/deploy/images/minio/Dockerfile
grep -Fq 'build: ./DocTrace-backend/deploy/images/minio' "$file"
sed -i 's|build: ./DocTrace-backend/deploy/images/minio|image: minio/minio:RELEASE.2025-09-07T16-13-09Z|' "$file"
mv "$recipe" "$tmp/recipe"
run repair-storage </dev/null >"$tmp/repair" 2>&1
run repair-storage </dev/null >>"$tmp/repair" 2>&1
cmp "$recipe" "$tmp/recipe"
cmp "$file" deploy/linux/compose.yaml
cmp "$tmp/before" "$cfgfile"
echo 'Testing old Caddy installation and rollback'
rm "$DOCTRACE_HOME/app/VERSION"
sed -i '/^      ARGUS_RAG_DEV_ADMIN_/d; /^  backend:$/,/^    depends_on:$/ { /^    volumes:$/d; /admin-init:/d; }' "$file"
sed -i '/^      DOCTRACE_CONFIG_KEY:/d; /^      DOCTRACE_TRUSTED_AI_ORIGINS:/d' "$file"
sed -i '/^DT_CONFIG_KEY=/d' "$cfgfile"
cp "$file" "$tmp/old-compose"
echo 'legacy installer' > "$DOCTRACE_HOME/install.sh"
sed -i '/^DT_ADMIN_USERNAME=/d' "$cfgfile"
cp "$cfgfile" "$tmp/upgrade-env"
echo '-- new column' >> "$DOCTRACE_HOME/app/sql/schema.sql"
reject update
grep -q '数据库结构文件有变化' "$tmp/err"
cp sql/schema.sql "$DOCTRACE_HOME/app/sql/schema.sql"
echo '  unknown: {}' >> "$file"
reject update
grep -q '不兼容的 Compose' "$tmp/err"
cp "$tmp/old-compose" "$file"
: > "$tmp/docker-calls"
dump_fail=1 reject update
grep -q '数据库备份校验失败' "$tmp/err"
build_fail=1 reject update
if grep -q ' stop ' "$tmp/docker-calls"; then exit 1; fi
cmp "$cfgfile" "$tmp/upgrade-env"
cutover_fail=1 reject update
grep -Eq "^DT_CONFIG_KEY='[0-9a-f]{64}'$" "$cfgfile"
sed '/^DT_CONFIG_KEY=/d' "$cfgfile" | cmp - "$tmp/upgrade-env"
cp "$cfgfile" "$tmp/upgrade-env"
grep -q '已恢复切换前' "$tmp/err"
grep -q 'image tag doctrace-backend:release-.* doctrace-backend:latest' "$tmp/docker-calls"
cmp "$file" "$tmp/old-compose"
grep -q 'legacy installer' "$DOCTRACE_HOME/install.sh"
[[ ! -e $DOCTRACE_HOME/previous-release ]]
has_admin=f run update <<< '2' > "$tmp/updated" 2>&1
grep -q '可稍后执行' "$tmp/updated"
cmp "$file" deploy/linux/compose.yaml
cmp "$cfgfile" "$tmp/upgrade-env"
backup="$DOCTRACE_HOME/$(cat "$DOCTRACE_HOME/previous-release")"
cmp "$backup/app/compose.yaml" "$tmp/old-compose"
cmp "$backup/secrets.env" "$cfgfile"
grep -q PGDMP "$backup/database.dump"
run rollback > "$tmp/rolled" 2>&1
cmp "$file" "$tmp/old-compose"
cmp "$cfgfile" "$tmp/upgrade-env"
has_admin=f expected_user=upgrade_ops run update <<< $'1\nupgrade_ops\n' > "$tmp/new-admin" 2>&1
grep -q '管理员 upgrade_ops 已就绪' "$tmp/new-admin"
[[ ! -e $admin_file ]]
sed '/^DT_ADMIN_USERNAME=/d' "$cfgfile" | cmp - "$tmp/upgrade-env"
if grep -Eq ' down |volume rm| up .* (db|search|storage)( |$)' "$tmp/docker-calls"; then exit 1; fi
echo 'PASS: guarded update, failed backup/build/cutover, fallback, manual rollback and admin choices'
export DOCTRACE_HOME="$tmp/deferred"
mkdir -p "$DOCTRACE_HOME"
run install <<< $'\n\n\n\n\n\nembed-only\n\n\n\n\n\n\n\n1' > "$tmp/deferred.log" 2>&1
grep -Fxq "DT_CHAT_KEY=''" "$DOCTRACE_HOME/secrets.env"
grep -Fxq "DT_EMBED_KEY='embed-only'" "$DOCTRACE_HOME/secrets.env"
grep -Fxq "DT_VISION_ENABLED='false'" "$DOCTRACE_HOME/secrets.env"
grep -Fxq "DT_WEB_ENABLED='false'" "$DOCTRACE_HOME/secrets.env"
echo 'PASS: deferred AI setup with embedding-only credentials'
export DOCTRACE_HOME="$tmp/other"
mkdir -p "$DOCTRACE_HOME"
dash_inputs=$'\n\n2\n\n\ndash-example\n\n\n\nembed-example\n\n\nbad-name\ndemo_user\ncustom-db-example\nstorage_user\ncustom-storage-example\ntoo-short\nexample-only-32-or-more-characters-here\n'
dash_inputs+=$'bad name\nops_1\nshort\nonlylettersplease\n12345678901234\n'
dash_inputs+="$(printf 'a1%.0s' {1..37})"
dash_inputs+=$'\nmismatch-test123\nother\ncustom-admin$123\ncustom-admin$123\n1'
expected_user=ops_1 run install <<< "$dash_inputs" >"$tmp/dash" 2>&1
grep -Fxq "DT_ADMIN_USERNAME='ops_1'" "$DOCTRACE_HOME/secrets.env"
grep -q '两次输入不一致' "$tmp/dash"
grep -q '系统管理员 ops_1 已就绪' "$tmp/dash"
[[ ! -e $DOCTRACE_HOME/app/admin-init/password ]]
if grep -Eq 'custom-admin|mismatch-test' "$tmp/dash" "$DOCTRACE_HOME/secrets.env" "$tmp/docker-calls"; then exit 1; fi
grep -q "DT_DASH_KEY='dash-example'" "$DOCTRACE_HOME/secrets.env"
grep -q "DT_VISION_ENABLED='false'" "$DOCTRACE_HOME/secrets.env"
grep -q "DT_BIND='127.0.0.1'" "$DOCTRACE_HOME/secrets.env"
grep -Fq '仅本机访问  http://127.0.0.1:18081' "$tmp/dash"
if grep -Fq '局域网候选地址' "$tmp/dash"; then exit 1; fi
cfgfile="$DOCTRACE_HOME/secrets.env"
grep -q "DT_DB_USER='demo_user'" "$cfgfile"
grep -q "DT_DB_PASSWORD='custom-db-example'" "$cfgfile"
grep -q "DT_ACCESS='storage_user'" "$cfgfile"
grep -q "DT_SECRET='custom-storage-example'" "$cfgfile"
grep -q "DT_JWT='example-only-32-or-more-characters-here'" "$cfgfile"
if grep -Eq 'custom-db-example|custom-storage-example|example-only-32|dash-example' "$tmp/dash"; then exit 1; fi

legacy_install() {
  local app="$DOCTRACE_HOME/app"
  sed -i 's/^  caddy:$/  web:/' "$app/compose.yaml"
  printf 'FROM nginx:1.28-alpine\n' > "$app/DocTrace-frontend/Dockerfile.linux"
  echo 'old config' > "$app/DocTrace-frontend/nginx.conf"
  mv "$app/DocTrace-frontend/Caddyfile" "$app/Caddyfile"
  echo 'legacy installer' > "$DOCTRACE_HOME/install.sh"
}

# 从 HTTP 旧安装启用 HTTPS，端口冲突时不触发迁移。
legacy_install
mv "$DOCTRACE_HOME/app/compose.https.yaml" "$tmp/"
mv "$DOCTRACE_HOME/app/Caddyfile" "$tmp/"
cp "$cfgfile" "$tmp/before-https"
if (https_busy=1 run enable-https <<< $'2\n192.168.1.20') >"$tmp/blocked" 2>&1; then exit 1; fi
grep -q 'TCP 443 已被占用' "$tmp/blocked"
cmp "$cfgfile" "$tmp/before-https"
run enable-https <<< $'2\n192.168.1.20' >"$tmp/local-https" 2>&1
grep -Fxq "DT_HTTPS_HOST='192.168.1.20'" "$cfgfile"
grep -Fxq "DT_HTTPS_MODE='local'" "$cfgfile"
grep -Fq 'DocTrace 已就绪：https://192.168.1.20' "$tmp/local-https"
grep -Fxq 'mock local root CA' "$DOCTRACE_HOME/local-ca.crt"
archive_fail=1 reject backup
grep -q ' start backend storage search caddy' "$tmp/docker-calls"
run backup > "$tmp/volume-backup"
archives=("$DOCTRACE_HOME"/backup-*)
[[ ${#archives[@]} == 1 ]]
cmp "$cfgfile" "$archives/secrets.env"
for f in objects elastic caddy-data caddy-config; do
  tar -tzf "$archives/$f.tar.gz" >/dev/null
done
grep -Fxq '  caddy:' "$DOCTRACE_HOME/app/compose.yaml"
grep -q ' stop web$' "$tmp/docker-calls"
sed '/^DT_HTTPS_/d' "$cfgfile" | cmp - "$tmp/before-https"
run status >"$tmp/status" 2>&1
grep -Eq 'compose\.https\.yaml ps$' "$tmp/https-compose"

# 从公网安装时拒绝内网地址，接受公网 IPv4 并保存短效证书模式。
export DOCTRACE_HOME="$tmp/public"
mkdir -p "$DOCTRACE_HOME"
admin_result=EXISTING run install <<< $'3\n192.168.1.20\n1.1.1.1\n2\n\n\ndash-example\n\n\n\nembed-example\n\n\n\n\n\n\n\n\n\n1' >"$tmp/public-https" 2>&1
grep -q '已有其他系统管理员，跳过创建' "$tmp/public-https"
[[ ! -e $DOCTRACE_HOME/app/admin-init/password ]]
grep -Fxq "DT_HTTPS_HOST='1.1.1.1'" "$DOCTRACE_HOME/secrets.env"
grep -Fxq "DT_HTTPS_MODE='public-ip'" "$DOCTRACE_HOME/secrets.env"
grep -Fq '地址无效' "$tmp/public-https"
grep -Fq 'DocTrace 已就绪：https://1.1.1.1' "$tmp/public-https"
[[ ! -e $DOCTRACE_HOME/local-ca.crt ]]

# 迁移现有公网 HTTPS。先模拟构建失败，再模拟接管端口后启动失败。
legacy_install
echo '# custom setting' >> "$DOCTRACE_HOME/app/compose.yaml"
echo '# original HTTPS overlay' > "$DOCTRACE_HOME/app/compose.https.yaml"
cp "$DOCTRACE_HOME/secrets.env" "$tmp/before-caddy"
: > "$tmp/docker-calls"
set +e
build_fail=1 run migrate-caddy > "$tmp/build-fail" 2>&1
build_code=$?
{ switch_fail=1 run migrate-caddy; } > "$tmp/switch-fail" 2>&1
switch_code=$?
set -e
[[ $build_code != 0 && $switch_code != 0 ]]
grep -q '恢复原入口' "$tmp/switch-fail"
grep -q ' up -d --no-build --no-deps caddy$' "$tmp/docker-calls"
if grep -Eq ' (stop|rm -sf) web$' "$tmp/docker-calls"; then exit 1; fi
grep -Fxq '  web:' "$DOCTRACE_HOME/app/compose.yaml"
grep -Fxq '# original HTTPS overlay' "$DOCTRACE_HOME/app/compose.https.yaml"
grep -Fxq 'legacy installer' "$DOCTRACE_HOME/install.sh"
grep -Fq 'FROM nginx:' "$DOCTRACE_HOME/app/DocTrace-frontend/Dockerfile.linux"
run migrate-caddy </dev/null > "$tmp/migration" 2>&1
run migrate-caddy </dev/null >> "$tmp/migration" 2>&1
grep -Fq 'DocTrace 已就绪：https://1.1.1.1' "$tmp/migration"
grep -Fxq '# custom setting' "$DOCTRACE_HOME/app/compose.yaml"
grep -Fxq '  caddy:' "$DOCTRACE_HOME/app/compose.yaml"
[[ $(grep -c ' rm -sf web$' "$tmp/docker-calls") == 1 ]]
cmp install.sh "$DOCTRACE_HOME/install.sh"
cmp deploy/linux/Caddyfile "$DOCTRACE_HOME/app/DocTrace-frontend/Caddyfile"
cmp deploy/linux/compose.https.yaml "$DOCTRACE_HOME/app/compose.https.yaml"
cmp "$tmp/before-caddy" "$DOCTRACE_HOME/secrets.env"
echo 'PASS: admin setup and retries, HTTP and HTTPS modes, Caddy migration and rollback, port checks, credentials, model options, build inputs and volume protection'
