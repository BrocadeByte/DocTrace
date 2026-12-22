#!/usr/bin/env bash
# DocTrace 单机安装。用 bash 执行，交互始终从终端读取，凭据不进入命令行。
set +x
set -Eeuo pipefail
umask 077

die() { printf '错误：%s\n' "$*" >&2; exit 1; }
info() { printf '\n==> %s\n' "$*"; }
base=/opt/doctrace
if (( EUID != 0 )); then base="$HOME/.local/share/doctrace"; fi
# 从已安装的入口运行时，沿用该目录（包括自定义目录）。
if [[ -f ${BASH_SOURCE[0]} && -f $(dirname "${BASH_SOURCE[0]}")/app/compose.yaml ]]; then
    base=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
fi
dir=${DOCTRACE_HOME:-$base}
project=doctrace
action=${1:-install}
cfg="$dir/secrets.env"
app="$dir/app"
work=
rollback_dir=
https_host=
https_mode=
cleanup() {
    if [[ -n $rollback_dir ]]; then restore_entry; fi
    if [[ -n $work && $work == "$dir"/.stage.* && -d $work ]]; then
        rm -rf -- "$work"
    fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM HUP

compose() {
    # 不把配置当 shell 脚本执行，避免外部同名变量覆盖已保存的数据库密码。
    local var
    local -a files=(-f "$app/compose.yaml")
    if [[ -n $https_host ]]; then files+=(-f "$app/compose.https.yaml"); fi
    for var in "${!DT_@}"; do unset "$var"; done
    unset COMPOSE_FILE COMPOSE_ENV_FILES COMPOSE_PROFILES
    docker compose --project-name "$project" --env-file "$cfg" "${files[@]}" "$@"
}

# 仅接受单行值，Compose 单引号保护美元符、井号和空格。
save_value() {
    local value=$2
    [[ $value != *"'"* && $value != *'\'* && $value != *[[:cntrl:]]* ]] ||
        die "$1 含单引号、反斜杠或控制符，请重新运行"
    printf "%s='%s'\n" "$1" "$value" >> "$work/secrets.env"
}
ask() {
    local prompt=$1 default=${2:-} secret=${3:-no}
    local -a opts=(-r)
    if [[ $secret == yes ]]; then opts+=(-s); fi
    while true; do
        printf '%s%s：' "$prompt" "${default:+ [$default]}" >&2
        IFS= read "${opts[@]}" answer <&3 || die '输入已中断'
        if [[ $secret == yes ]]; then printf '\n' >&2; fi
        answer=${answer:-$default}
        [[ $answer =~ [^[:space:]] ]] && return 0
        printf '此项必填。\n' >&2
    done
}
choice() {
    while true; do
        ask "$1" "$2"
        [[ $answer =~ ^[$3]$ ]] && return 0
        printf '请输入列出的选项。\n' >&2
    done
}
url() {
    while true; do
        ask "$1" "$2"
        answer=${answer%/}
        if [[ $answer =~ ^https?://[a-zA-Z0-9._-]+(:[0-9]+)?(/[a-zA-Z0-9._~/-]*)?$ ]]; then
            if [[ $answer == http://* ]]; then
                choice_url=$answer
                choice '此地址将明文传输密钥，仅限可信网络，继续？1 是 / 2 否' 2 12
                [[ $answer == 1 ]] || continue
                answer=$choice_url
            fi
            return 0
        fi
        printf '请输入 http(s) 服务基础地址，不带账号、查询参数或密钥。\n' >&2
    done
}
random_hex() { openssl rand -hex "$1"; }
# 每项独立生成，只有首次配置会进入这里。密码和密钥始终隐藏输入。
credential() {
    local label=$1 kind=$2 bytes=$3 random
    local -a opts=(-r)
    if [[ $kind == password || $kind == jwt ]]; then opts+=(-s); fi
    while true; do
        printf '%s（回车随机生成）：' "$label" >&2
        IFS= read "${opts[@]}" answer <&3 || die '输入已中断'
        if [[ $kind == password || $kind == jwt ]]; then printf '\n' >&2; fi
        if [[ -z $answer ]]; then
            random=$(random_hex "$bytes") || die '随机生成失败'
            [[ ${#random} == $((bytes * 2)) ]] || die '随机值长度异常'
            answer=$random
            if [[ $kind == db_user ]]; then answer="dt_$random"; fi
            return 0
        fi
        case $kind in
            db_user)
                [[ $answer =~ ^[a-z_][a-z0-9_]{0,62}$ && $answer != pg_* ]] && return 0
                echo '请使用小写字母、数字或下划线，不能以数字或 pg_ 开头，最长 63 位。' >&2 ;;
            storage_user)
                [[ $answer =~ ^[a-zA-Z0-9][a-zA-Z0-9_-]{2,19}$ ]] && return 0
                echo '请用 3 到 20 位字母、数字、下划线或短横线，以字母或数字开头。' >&2 ;;
            password|jwt)
                local min=12
                if [[ $kind == jwt ]]; then min=32; fi
                if (( ${#answer} >= min )) && [[ $answer != *[[:space:][:cntrl:]]* && $answer != *"'"* && $answer != *'\'* && $answer != *'${'* ]]; then
                    return 0
                fi
                echo "至少 $min 位，请避开空白、控制符、单引号、反斜杠和变量占位符。" >&2 ;;
        esac
    done
}
open_terminal() {
    exec 3<>/dev/tty || die '需要交互终端，请从终端执行 bash install.sh'
}

ipv4() {
    local octet part='(0|[1-9][0-9]{0,2})'
    [[ $1 =~ ^$part\.$part\.$part\.$part$ ]] || return 1
    local -a octets
    IFS=. read -r -a octets <<< "$1"
    for octet in "${octets[@]}"; do
        (( octet <= 255 )) || return 1
    done
}

local_host() {
    [[ $1 == localhost ]] || {
        ipv4 "$1" && [[ $1 =~ ^(10\.|127\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.) ]]
    }
}

https_mode_for() {
    local label='[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?' tld='[a-z]([a-z0-9-]{0,61}[a-z0-9])?'
    if [[ $1 == local ]]; then
        local_host "$2" || return 1
        echo local
    elif ipv4 "$2"; then
        ! local_host "$2" || return 1
        echo public-ip
    elif [[ ${#2} -le 253 && $2 =~ ^($label\.)+$tld$ ]]; then
        echo domain
    else
        return 1
    fi
}

ask_https() {
    local type=$1 port
    if [[ -z $https_host ]] && command -v ss >/dev/null; then
        for port in 80 443; do
            [[ -z $(ss -H -ltn "sport = :$port") ]] || die "TCP $port 已被占用，请先确认现有入口的处理方式"
        done
    fi
    if [[ $type == local ]]; then
        printf '使用本地 CA，客户端需信任导出的根证书。仅在可信网络测试。\n'
    else
        printf '请将域名解析到服务器，或使用服务器的公网 IPv4。公网须能直达 TCP 80 和 443。\n'
    fi
    while true; do
        if [[ $type == local ]]; then
            ask '请输入测试机的内网 IPv4 或 localhost'
        else
            ask '请输入公网域名或公网 IPv4'
        fi
        https_host=${answer,,}
        if https_mode=$(https_mode_for "$type" "$https_host"); then return; fi
        printf '地址无效，请输入裸地址，不带协议、端口或路径。\n' >&2
    done
}

configure() {
    local provider model embed_model embed_url embed_key embed_path
    local answer choice_url port bind chat_key='' dash_key='' chat_url=https://api.openai.com
    local dash_url=https://dashscope.aliyuncs.com vision=true vision_url='' vision_model='' vision_key='' web=false web_key=''
    open_terminal
    info '1/6 访问方式'
    printf '%s\n' \
        '  1. 仅本机访问（默认）' \
        '     适合本机测试或同机反向代理。装在虚拟机里时，宿主机浏览器无法直接访问。' \
        '  2. 局域网访问' \
        '     从 Windows 等宿主机访问虚拟机时选此项，使用虚拟机 IP 和网页端口。' \
        '     将监听所有 IPv4 网卡，请限制访问范围，避免暴露到公网。' \
        '  3. 公网 HTTPS（Let’s Encrypt 免费证书，自动续期）' \
        '  4. 内网 HTTPS 测试（本地 CA）'
    choice '请选择访问方式' 1 1234
    bind=127.0.0.1
    port=18081
    case $answer in
        2) bind=0.0.0.0 ;;
        3) ask_https public ;;
        4) ask_https local ;;
    esac
    if [[ -z $https_host ]]; then
        while true; do
            ask '网页端口' 18081
            if [[ $answer =~ ^[1-9][0-9]{0,4}$ ]] && ((answer >= 1024 && answer <= 65535)); then
                port=$answer
                if command -v ss >/dev/null && [[ -n $(ss -H -ltn "sport = :$port") ]]; then
                    printf '端口被占用，请另选。\n' >&2
                    continue
                fi
                break
            fi
            printf '请输入 1024 到 65535 之间的端口。\n' >&2
        done
    fi
    info '2/6 对话模型（所有 Key 均隐藏输入）'
    choice '1 OpenAI 兼容接口（含 DeepSeek） / 2 阿里云 DashScope 原生接口' 1 12
    if [[ $answer == 1 ]]; then
        provider=openai
        url '对话基础地址，例如 https://api.deepseek.com（自动追加 /v1/chat/completions）' ''
        chat_url=${answer%/v1}
        ask '对话模型名，按供应商控制台填写'; model=$answer
        ask '对话 API Key' '' yes; chat_key=$answer
    else
        provider=dashscope
        url 'DashScope 原生基础地址' "$dash_url"; dash_url=$answer
        ask '对话模型名' qwen-plus; model=$answer
        ask 'DashScope API Key' '' yes; dash_key=$answer
    fi
    info '3/6 向量模型（必须支持 512 维，不会自动复用对话密钥）'
    url '向量服务基础地址' https://dashscope.aliyuncs.com/compatible-mode
    embed_url=${answer%/v1}
    ask '向量接口路径' /v1/embeddings
    [[ $answer == /* && $answer != //* && $answer != *[[:space:]]* ]] || die '向量路径必须以单个 / 开头'
    embed_path=$answer
    ask '向量模型名' text-embedding-v3; embed_model=$answer
    ask '向量 API Key' '' yes; embed_key=$answer
    info '4/6 PDF 与 Word 图像解析（启用后可能向模型发送图片）'
    choice '1 关闭 / 2 复用支持图片的对话模型 / 3 独立 OpenAI 兼容视觉服务' 1 123
    case $answer in
        1) vision=false ;;
        3) url '视觉服务基础地址' ''; vision_url=${answer%/v1}
           ask '视觉模型名'; vision_model=$answer
           ask '视觉 API Key' '' yes; vision_key=$answer ;;
    esac
    info '5/6 可选联网搜索'
    choice '启用 You.com 网页搜索与阅读？1 否 / 2 是' 1 12
    if [[ $answer == 2 ]]; then
        web=true
        ask 'You.com API Key' '' yes; web_key=$answer
    fi
    info '6/6 本机服务凭据（全部可以直接回车，统一保存到 secrets.env）'
    local db_user password access secret jwt
    credential '数据库用户名' db_user 8; db_user=$answer
    credential '数据库密码' password 24; password=$answer
    credential 'MinIO 用户名' storage_user 10; access=$answer
    credential 'MinIO 密码' password 24; secret=$answer
    credential 'JWT 签名密钥' jwt 32; jwt=$answer
    local endpoint="http://$bind:$port"
    if [[ -n $https_host ]]; then endpoint="https://$https_host"; fi
    printf '\n目录 %s，网页 %s，对话 %s，向量 %s，视觉 %s，联网 %s\n' "$dir" "$endpoint" "$model" "$embed_model" "$vision" "$web"
    choice '保存配置并开始部署？1 是 / 2 取消' 1 12
    [[ $answer == 1 ]] || exit 0
    exec 3>&-
    save_value DT_PORT "$port"
    save_value DT_BIND "$bind"
    if [[ -n $https_host ]]; then
        save_value DT_HTTPS_HOST "$https_host"
        save_value DT_HTTPS_MODE "$https_mode"
    fi
    save_value DT_DB_USER "$db_user"
    save_value DT_DB_PASSWORD "$password"
    save_value DT_JWT "$jwt"
    save_value DT_ACCESS "$access"
    save_value DT_SECRET "$secret"
    save_value DT_PROVIDER "$provider"
    save_value DT_CHAT_MODEL "$model"
    save_value DT_CHAT_URL "$chat_url"
    save_value DT_CHAT_KEY "$chat_key"
    save_value DT_DASH_URL "$dash_url"
    save_value DT_DASH_KEY "$dash_key"
    save_value DT_EMBED_URL "$embed_url"
    save_value DT_EMBED_PATH "$embed_path"
    save_value DT_EMBED_MODEL "$embed_model"
    save_value DT_EMBED_KEY "$embed_key"
    save_value DT_VISION_ENABLED "$vision"
    save_value DT_VISION_MODEL "$vision_model"
    save_value DT_VISION_URL "$vision_url"
    save_value DT_VISION_KEY "$vision_key"
    save_value DT_WEB_ENABLED "$web"
    save_value DT_WEB_KEY "$web_key"
}

load_source() {
    local src script=${BASH_SOURCE[0]}
    if [[ -f $script && -d $(dirname "$script")/deploy/linux ]]; then
        src=$(cd "$(dirname "$script")" && pwd)
    else
        info '下载 BrocadeByte/DocTrace 的 master 源码' >&2
        src="$work/source"
        mkdir "$src" || return 1
        curl --proto '=https' --proto-redir '=https' --retry 3 -fsSL \
            https://codeload.github.com/BrocadeByte/DocTrace/tar.gz/refs/heads/master -o "$work/source.tgz" || return 1
        tar -xzf "$work/source.tgz" -C "$src" --strip-components=1 --no-same-owner || return 1
    fi
    [[ -f $src/deploy/linux/compose.yaml && -f $src/install.sh ]] || die '源码缺少单机部署文件'
    printf '%s\n' "$src"
}

copy_frontend_config() {
    local src=$1 dest=$2
    cp "$src/deploy/linux/compose.https.yaml" "$dest/"
    cp "$src/deploy/linux/frontend.Dockerfile" "$dest/DocTrace-frontend/Dockerfile.linux"
    cp "$src/deploy/linux/Caddyfile" "$dest/DocTrace-frontend/"
}

# 只复制构建需要的文件，避免把本地配置、Git 历史和依赖缓存放入 Docker 上下文。
prepare_source() {
    local src dest="$work/app"
    src=$(load_source)
    mkdir "$dest"
    (
        cd "$src"
        tar --exclude='application-local.*' --exclude='local.yml' --exclude='local.yaml' \
            --exclude='.env*' --exclude='*.pem' --exclude='*.key' -cf - \
            sql/schema.sql DocTrace-backend/{pom.xml,src/main,deploy/images/{elasticsearch,minio}/Dockerfile} \
            DocTrace-frontend/{package.json,package-lock.json,index.html,env.d.ts,tsconfig*.json,vite.config.ts,src,public}
    ) | tar -xf - -C "$dest"
    cp "$src/deploy/linux/compose.yaml" "$dest/"
    cp "$src/deploy/linux/backend.Dockerfile" "$dest/DocTrace-backend/Dockerfile.linux"
    copy_frontend_config "$src" "$dest"
    chmod 644 "$dest/sql/schema.sql"
    chmod -R a+rX "$dest/DocTrace-frontend/public"
    cp "$src/install.sh" "$work/install.sh"
    chmod 700 "$work/install.sh"
}

check_tools() {
    local tool
    for tool in docker curl openssl tar flock stat sed awk; do
        command -v "$tool" >/dev/null || die "缺少 $tool，请先安装"
    done
    docker info >/dev/null 2>&1 || die '请启动 Docker 并确认当前用户具有访问权限'
    docker compose version >/dev/null 2>&1 || die '需要 Docker Compose v2 插件'
    docker compose up --help | grep -F -- '--wait-timeout' >/dev/null || die '请升级到支持 --wait-timeout 的 Docker Compose v2'
}

site_ready() {
    local host=$1
    shift
    curl --noproxy '*' "$@" -fsS --max-time 4 "$host/" 2>/dev/null | grep -i '<div id="app"' >/dev/null &&
        [[ $(curl --noproxy '*' "$@" -s --max-time 4 -o /dev/null -w '%{http_code}' "$host/api/auth/me") == 401 ]]
}

ready_https() {
    local url="https://$https_host" ca='' i
    local -a opts=(--connect-to "$https_host:443:127.0.0.1:443")
    info '等待 HTTPS 证书并检查网页和 API'
    if [[ $https_mode == local ]]; then
        if [[ -z $work ]]; then work=$(mktemp -d "$dir/.stage.XXXXXXXX"); fi
        ca="$work/local-ca.crt"
        opts+=(--cacert "$ca")
    fi
    for ((i=0; i<30; i++)); do
        if [[ -n $ca && ! -s $ca ]]; then
            if ! compose exec -T caddy cat /data/caddy/pki/authorities/local/root.crt > "$ca" 2>/dev/null; then
                : > "$ca"
            fi
        fi
        if site_ready "$url" "${opts[@]}"; then
            info "DocTrace 已就绪：$url"
            if [[ -n $ca ]]; then
                mv "$ca" "$dir/local-ca.crt"
                printf '内网测试请在客户端信任根证书  %s/local-ca.crt\n' "$dir"
            else
                printf '本机证书和 API 检查通过，请从外网浏览器打开 %s 验证访问。\n' "$url"
            fi
            return
        fi
        sleep 2
    done
    die "HTTPS 尚未通过检查。运行 bash $dir/install.sh logs 查看 Caddy 日志，核对访问地址与端口，再运行 start"
}

ready() {
    if [[ -n $https_host ]]; then ready_https; return; fi
    local port bind host ip i
    port=$(sed -n "s/^DT_PORT='\\([0-9]*\\)'$/\\1/p" "$cfg")
    bind=$(sed -n "s/^DT_BIND='\\([0-9.]*\\)'$/\\1/p" "$cfg")
    [[ $port =~ ^[0-9]+$ && ( $bind == 127.0.0.1 || $bind == 0.0.0.0 ) ]] || die '请检查 secrets.env 的端口与监听地址'
    host="http://127.0.0.1:$port"
    for ((i=0; i<30; i++)); do
        if site_ready "$host"; then
            info 'DocTrace 已就绪（本机网页和 API 检查通过）'
            if [[ $bind == 0.0.0.0 ]]; then
                # 排除常见容器网桥，列出候选地址。外部可达性仍需在宿主机验证。
                local addresses
                addresses=$(ip -o -4 addr show scope global 2>/dev/null | awk '
                    $2 !~ /^(docker[0-9]+|br-|veth|virbr)/ { split($4, a, "/"); print a[1] }
                ' || true)
                if [[ -n $addresses ]]; then
                    for ip in $addresses; do
                        printf '局域网候选地址  http://%s:%s\n' "$ip" "$port"
                    done
                else
                    printf '局域网访问  http://<服务器或虚拟机的 IPv4 地址>:%s\n' "$port"
                fi
                printf '请在宿主机浏览器验证访问。当前监听所有 IPv4 网卡。\n'
            else
                printf '仅本机访问  %s\n' "$host"
                printf '如需从宿主机访问虚拟机，请将 secrets.env 中的 DT_BIND 改为 0.0.0.0 后运行 start。\n'
            fi
            printf '首页可注册账号。请通过上传一份文档并提问验证模型配置。\n'
            printf '管理命令  bash %q status | start | stop | restart | logs\n' "$dir/install.sh"
            return
        fi
        sleep 2
    done
    die "网页或 API 未通过检查，运行 bash $dir/install.sh logs 查看日志"
}

restore_entry() {
    local legacy_service=web
    info '切换未完成，正在恢复原入口' >&2
    if [[ -n $https_host ]]; then
        legacy_service=caddy
    elif grep -Fxq '  caddy:' "$app/compose.yaml"; then
        compose rm -sf caddy || true
    fi
    cp -p "$rollback_dir/compose.yaml" "$app/"
    cp -p "$rollback_dir/Dockerfile.linux" "$app/DocTrace-frontend/"
    cp -p "$rollback_dir/install.sh" "$dir/"
    if [[ -f $rollback_dir/compose.https.yaml ]]; then
        cp -p "$rollback_dir/compose.https.yaml" "$app/"
    elif [[ -f $app/compose.https.yaml ]]; then
        mv "$app/compose.https.yaml" "$work/"
    fi
    if [[ -f $app/DocTrace-frontend/Caddyfile ]]; then mv "$app/DocTrace-frontend/Caddyfile" "$work/"; fi
    compose up -d --no-build --no-deps "$legacy_service" || printf '请检查原入口，备份位置 %s\n' "$rollback_dir" >&2
}

# 分阶段构建，切换失败时用原入口镜像和配置恢复服务。
migrate_caddy() {
    local src stage backup
    if grep -Fxq '  caddy:' "$app/compose.yaml"; then
        info '已使用 Caddy 托管前端'
        return
    fi
    grep -Fxq '  web:' "$app/compose.yaml" &&
        grep -Fq 'FROM nginx:' "$app/DocTrace-frontend/Dockerfile.linux" ||
        die '未识别到原版 Nginx 部署，请检查安装目录'

    work=$(mktemp -d "$dir/.stage.XXXXXXXX")
    src=$(load_source)
    stage="$work/app"
    mkdir "$stage"
    cp -a "$app/DocTrace-frontend" "$stage/"
    copy_frontend_config "$src" "$stage"
    # 仅重命名原 web 服务，保留其余服务和用户已有配置。
    sed 's/^  web:$/  caddy:/' "$app/compose.yaml" > "$stage/compose.yaml"
    cp "$src/install.sh" "$work/install.sh"
    chmod 700 "$work/install.sh"
    info '构建 Caddy 前端镜像并验证入口配置'
    app="$stage" compose config -q
    app="$stage" compose build caddy
    app="$stage" compose run --rm --no-deps caddy caddy adapt --config /etc/caddy/Caddyfile >/dev/null

    backup=$(mktemp -d "$dir/before-caddy.XXXXXXXX")
    cp -p "$dir/install.sh" "$app/compose.yaml" "$app/DocTrace-frontend/Dockerfile.linux" "$backup/"
    if [[ -f $app/compose.https.yaml ]]; then cp -p "$app/compose.https.yaml" "$backup/"; fi
    info "旧入口配置已备份至 $backup"
    rollback_dir=$backup
    if [[ -z $https_host ]]; then compose stop web; fi
    mv "$stage/DocTrace-frontend/"{Dockerfile.linux,Caddyfile} "$app/DocTrace-frontend/"
    mv "$stage/compose.https.yaml" "$stage/compose.yaml" "$app/"
    mv "$work/install.sh" "$dir/install.sh"
    compose up -d --no-build --wait --wait-timeout 420 caddy
    ready
    rollback_dir=
    # 只移除原项目的 web 服务，避免清理其他自定义容器。
    app="$backup" https_host='' compose rm -sf web
    if [[ -f $app/Caddyfile ]]; then mv "$app/Caddyfile" "$backup/"; fi
    if [[ -f $app/DocTrace-frontend/nginx.conf ]]; then mv "$app/DocTrace-frontend/nginx.conf" "$backup/"; fi
    info 'Caddy 已接管前端和 API'
}

enable_https() {
    local answer original_host=$https_host original_mode=$https_mode new_host new_mode
    open_terminal
    choice '启用 HTTPS：1 公网证书 / 2 内网测试' 1 12
    if [[ $answer == 1 ]]; then ask_https public; else ask_https local; fi
    exec 3>&-

    if grep -Fxq '  web:' "$app/compose.yaml"; then
        # 先按原访问方式切换入口，迁移成功后再启用新证书。
        new_host=$https_host
        new_mode=$https_mode
        https_host=$original_host
        https_mode=$original_mode
        migrate_caddy
        https_host=$new_host
        https_mode=$new_mode
    fi
    if [[ -z $work ]]; then work=$(mktemp -d "$dir/.stage.XXXXXXXX"); fi
    sed '/^DT_HTTPS_HOST=/d; /^DT_HTTPS_MODE=/d' "$cfg" > "$work/secrets.env"
    save_value DT_HTTPS_HOST "$https_host"
    save_value DT_HTTPS_MODE "$https_mode"
    (cfg="$work/secrets.env"; compose config -q) || die '无法应用 HTTPS 配置，请升级 Docker Compose v2'
    mv "$work/secrets.env" "$cfg"
    info 'HTTPS 配置已保存，将复用现有服务数据'
}

# 旧安装只迁移已知的镜像行，保留其他服务、自定义配置和原数据卷。
repair_storage() {
    local file="$dir/app/compose.yaml" target="$dir/app/DocTrace-backend/deploy/images/minio"
    local source_dir old='    image: minio/minio:RELEASE.2025-09-07T16-13-09Z'
    local replacement='    build: ./DocTrace-backend/deploy/images/minio'
    source_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
    local recipe="$source_dir/DocTrace-backend/deploy/images/minio/Dockerfile"
    [[ -f $recipe ]] || die '请从新版源码目录运行 bash install.sh repair-storage'
    if grep -Fxq "$replacement" "$file" && [[ -f $target/Dockerfile ]]; then
        info '已使用源码构建 MinIO'
        return
    fi
    [[ ! -L $file ]] && grep -Fxq "$old" "$file" || die '未找到原版 MinIO 镜像行，保留现有配置，请手动核对'
    work=$(mktemp -d "$dir/.stage.XXXXXXXX")
    mkdir -p "$target"
    if [[ -e $target/Dockerfile ]]; then
        cmp -s "$recipe" "$target/Dockerfile" || die '存在自定义 MinIO Dockerfile，已停止迁移'
    else
        cp "$recipe" "$target/Dockerfile"
    fi
    awk -v old="$old" -v new="$replacement" '$0 == old { $0=new; n++ } { print } END { if (n!=1) exit 1 }' "$file" > "$work/compose.yaml"
    cp -p "$file" "$dir/compose.before-minio.$(date +%s).yaml"
    mv "$work/compose.yaml" "$file"
    info '已切换 MinIO 构建方式，原凭据及卷保持不变'
}

main() {
    case "$action" in
        -h|--help|help) echo 'bash install.sh [install|migrate-caddy|enable-https|repair-storage|start|stop|restart|status|logs]'; return ;;
        install|migrate-caddy|enable-https|repair-storage|start|stop|restart|status|logs) ;;
        *) die '未知命令，请用 --help 查看用法' ;;
    esac
    [[ $(uname -s) == Linux ]] || die '请在 Linux 主机运行'
    [[ $dir == /* && $dir != / && ! -L $dir && $dir != *'/../'* && $dir != */.. ]] || die '安装目录需为独立的绝对路径'
    check_tools
    if [[ ! -e $dir && $action == install ]]; then mkdir -p -m 700 "$dir"; fi
    [[ -d $dir && -O $dir ]] || die "目录不存在或不属于当前用户：$dir"
    [[ $(stat -c %a "$dir") == 700 ]] || die "要求独立私有目录（权限 700）：$dir"
    exec 9>>"$dir/install.lock"
    flock -n 9 || die '已有 DocTrace 管理命令正在运行'
    if [[ ! -f $cfg ]]; then
        [[ $action == install ]] || die '请先安装'
        [[ ! -e $dir/app && ! -e $dir/install.sh ]] || die '原配置缺失，请从备份恢复 secrets.env'
        local resources vol
        resources=$(docker volume ls -q --filter "label=com.docker.compose.project=$project")
        for vol in postgres objects elastic; do
            if docker volume inspect "${project}_$vol" >/dev/null 2>&1; then
                die '发现同名数据卷，请核对原有部署，不会覆盖数据'
            fi
        done
        [[ -z $resources ]] || die '发现已存在的 DocTrace 数据卷，请使用原安装目录和配置'
        resources=$(docker ps -aq --filter "label=com.docker.compose.project=$project")
        [[ -z $resources ]] || die '已有同名 Compose 项目，请使用原目录'
        work=$(mktemp -d "$dir/.stage.XXXXXXXX")
        prepare_source
        configure
        chmod 600 "$work/secrets.env"
        mv "$work/secrets.env" "$cfg"
        mv "$work/app" "$dir/app"
        mv "$work/install.sh" "$dir/install.sh"
        printf '私有配置已保存至 %s，请在安全位置备份。\n' "$cfg"
    else
        [[ -f $dir/app/compose.yaml && -O $cfg && ! -L $cfg ]] || die '安装文件不完整，请检查安装目录'
        [[ $(stat -c %a "$cfg") == 600 ]] || die '请将 secrets.env 权限恢复为 600'
        https_host=$(sed -n "s/^DT_HTTPS_HOST='\([^']*\)'$/\1/p" "$cfg")
        https_mode=$(sed -n "s/^DT_HTTPS_MODE='\([^']*\)'$/\1/p" "$cfg")
        if [[ -n $https_host || -n $https_mode ]]; then
            local type=public
            if [[ $https_mode == local ]]; then type=local; fi
            [[ -n $https_mode && $(https_mode_for "$type" "$https_host") == "$https_mode" ]] ||
                die '请检查 secrets.env 的 HTTPS 地址与模式'
        fi
        if [[ $action == install ]]; then info '检测到已有安装，复用原源码、数据卷和配置'; fi
    fi
    case "$action" in
        migrate-caddy) migrate_caddy; return ;;
        enable-https) enable_https ;;
        repair-storage) repair_storage ;;
        stop) compose stop; return ;;
        status) compose ps; return ;;
        logs) flock -u 9; compose logs --tail 100 -f; return ;;
        restart) compose stop ;;
    esac
    if [[ -r /proc/sys/vm/max_map_count ]] && (( $(cat /proc/sys/vm/max_map_count) < 262144 )); then
        printf '提示：若 Elasticsearch 启动失败，请检查 vm.max_map_count，建议至少为 262144。\n' >&2
    fi
    compose config -q
    # 串行构建，减少小型虚拟机同时运行 Maven 和 Node 的内存压力。
    export COMPOSE_PARALLEL_LIMIT=1
    info '构建并启动服务，首次运行需要拉取镜像和构建依赖'
    if ! compose up -d --build --wait --wait-timeout 420; then
        compose ps || true
        die "部署未完成，配置和数据已保留。运行 bash $dir/install.sh logs 检查后重新 start"
    fi
    ready
}

if [[ ${BASH_SOURCE[0]} == "$0" ]]; then
    main "$@"
fi
