#!/bin/bash
# =============================================================
# OntoMind 镜像导出脚本
# 在构建环境（当前机器）上执行，导出镜像和配置到部署包
# 用法: bash docker/deploy-export.sh [输出目录]
# =============================================================

set -e

# 自动检测项目根目录（向上查找包含 docker/ 目录的位置）
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
if [ -f "${SCRIPT_DIR}/docker-compose.yml" ]; then
    # 脚本在 docker/ 目录下执行
    PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
    DOCKER_DIR="${SCRIPT_DIR}"
else
    # 脚本在项目根目录下执行
    PROJECT_ROOT="$(pwd)"
    DOCKER_DIR="${PROJECT_ROOT}/docker"
fi

if [ ! -f "${DOCKER_DIR}/docker-compose.yml" ]; then
    echo "错误: 找不到 docker/docker-compose.yml，请在项目目录中执行此脚本"
    exit 1
fi

# 默认输出到项目目录
DEFAULT_OUTPUT="${PROJECT_ROOT}/ontomind-deploy"

OUTPUT_DIR="${1:-${DEFAULT_OUTPUT}}"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
PACKAGE_NAME="ontomind-deploy-${TIMESTAMP}"
PACKAGE_DIR="${OUTPUT_DIR}/${PACKAGE_NAME}"

echo "=== OntoMind 部署包导出 ==="
echo "项目根目录: ${PROJECT_ROOT}"
echo "输出目录: ${OUTPUT_DIR}"

# 1. 创建目录结构
echo "[1/5] 创建目录结构..."
mkdir -p "${PACKAGE_DIR}/docker/nginx"
mkdir -p "${PACKAGE_DIR}/scripts"

# 2. 复制配置文件
echo "[2/5] 复制配置文件..."
cp "${DOCKER_DIR}/docker-compose.yml" "${PACKAGE_DIR}/docker/"
cp "${DOCKER_DIR}/.env" "${PACKAGE_DIR}/docker/"
cp "${DOCKER_DIR}/nginx/nginx.conf" "${PACKAGE_DIR}/docker/nginx/"

# 如果有 SSL 证书目录，也复制
if [ -d "${DOCKER_DIR}/nginx/ssl" ]; then
    cp -r "${DOCKER_DIR}/nginx/ssl" "${PACKAGE_DIR}/docker/nginx/"
fi

# 3. 复制数据库初始化脚本
if [ -f "${PROJECT_ROOT}/create_database.sql" ]; then
    cp "${PROJECT_ROOT}/create_database.sql" "${PACKAGE_DIR}/"
fi

# 3. 导出 Docker 镜像
echo "[3/5] 导出 Docker 镜像（这可能需要几分钟）..."

# 需要导出的镜像列表（自建镜像 + 基础镜像）
IMAGES=(
    "ontomind/server:latest"
    "ontomind/agent:latest"
    "ontomind/frontend:latest"
    "postgres:16-alpine"
    "redis:7-alpine"
)

# 检查哪些镜像存在
EXPORT_IMAGES=()
for img in "${IMAGES[@]}"; do
    if docker image inspect "$img" >/dev/null 2>&1; then
        EXPORT_IMAGES+=("$img")
        echo "  ✓ 找到镜像: $img"
    else
        echo "  ✗ 镜像不存在，跳过: $img"
    fi
done

if [ ${#EXPORT_IMAGES[@]} -eq 0 ]; then
    echo "错误: 没有找到任何镜像，请先构建镜像"
    exit 1
fi

echo "  导出 ${#EXPORT_IMAGES[@]} 个镜像..."

# 检测是否在 WSL 环境
IS_WSL=0
if grep -qi microsoft /proc/version 2>/dev/null; then
    IS_WSL=1
fi

# WSL + 中文路径可能导致 docker save 失败，先导出到 /tmp
if [ $IS_WSL -eq 1 ]; then
    echo "  (检测到 WSL 环境，使用临时目录导出)"
    TEMP_TAR="/tmp/ontomind-images-${TIMESTAMP}.tar"
    if ! docker save -o "$TEMP_TAR" "${EXPORT_IMAGES[@]}"; then
        echo "错误: docker save 执行失败"
        exit 1
    fi
    # 复制到目标目录（cp 不保留时间戳/权限，避免 WSL + NTFS 告警）
    cp "$TEMP_TAR" "${PACKAGE_DIR}/images.tar" && rm -f "$TEMP_TAR"
else
    if ! docker save -o "${PACKAGE_DIR}/images.tar" "${EXPORT_IMAGES[@]}"; then
        echo "错误: docker save 执行失败"
        exit 1
    fi
fi

# 检查文件是否真的创建成功
if [ ! -f "${PACKAGE_DIR}/images.tar" ]; then
    echo "错误: 镜像文件未创建成功"
    exit 1
fi

IMAGE_SIZE=$(du -sh "${PACKAGE_DIR}/images.tar" 2>/dev/null | cut -f1)
echo "  镜像包大小: ${IMAGE_SIZE:-未知}"

# 5. 生成部署脚本
echo "[4/5] 生成部署脚本..."

cat > "${PACKAGE_DIR}/deploy.sh" << 'DEPLOY_EOF'
#!/bin/bash
# =============================================================
# OntoMind 部署脚本
# 在目标 Linux 服务器上执行
# 用法: sudo bash deploy.sh [命令]
# 命令:
#   install   - 首次安装（导入镜像 + 启动服务）
#   start     - 启动服务
#   stop      - 停止服务
#   restart   - 重启服务
#   status    - 查看服务状态
#   logs      - 查看日志
#   update    - 更新镜像（重新导入 images.tar）
#   uninstall - 卸载（停止并删除容器和卷）
# =============================================================

set -e

COMPOSE_DIR="$(cd "$(dirname "$0")/docker" && pwd)"
ENV_FILE="${COMPOSE_DIR}/.env"

# 颜色输出
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

info()  { echo -e "${GREEN}[INFO]${NC} $*"; }
warn()  { echo -e "${YELLOW}[WARN]${NC} $*"; }
error() { echo -e "${RED}[ERROR]${NC} $*"; exit 1; }

# 检查 Docker
check_docker() {
    if ! command -v docker &>/dev/null; then
        error "Docker 未安装，请先安装 Docker: https://docs.docker.com/engine/install/"
    fi
    if ! docker info &>/dev/null; then
        error "Docker 未运行，请先启动 Docker 服务"
    fi
    if ! docker compose version &>/dev/null; then
        error "Docker Compose V2 未安装，请更新 Docker 或安装 docker-compose-plugin"
    fi
    info "Docker 环境检查通过"
}

# 导入镜像
import_images() {
    local image_tar="$(cd "$(dirname "$0")" && pwd)/images.tar"
    if [ ! -f "$image_tar" ]; then
        error "镜像文件不存在: ${image_tar}"
    fi
    info "导入 Docker 镜像（这可能需要几分钟）..."
    docker load -i "$image_tar"
    info "镜像导入完成"
    docker images | grep "ontomind"
}

# 首次安装
do_install() {
    info "=== OntoMind 首次安装 ==="
    check_docker

    # 检查 .env 文件
    if [ ! -f "$ENV_FILE" ]; then
        warn ".env 文件不存在，将使用默认配置"
        warn "建议先编辑 ${ENV_FILE} 修改密码和密钥"
        read -p "是否继续？(y/N) " confirm
        [[ "$confirm" != "y" && "$confirm" != "Y" ]] && exit 0
    fi

    # 导入镜像
    import_images

    # 初始化数据库
    if [ -f "$(cd "$(dirname "$0")" && pwd)/create_database.sql" ]; then
        info "将在容器启动后自动创建数据库（PostgreSQL 镜像会自动初始化）"
    fi

    # 启动服务
    info "启动服务..."
    cd "$COMPOSE_DIR"
    docker compose up -d

    info "等待服务启动..."
    sleep 10

    # 检查状态
    do_status

    echo ""
    info "=== 安装完成 ==="
    info "访问地址: http://$(hostname -I 2>/dev/null | awk '{print $1}' || echo '服务器IP'):17386/ontomind"
    info "管理命令: bash deploy.sh [start|stop|restart|status|logs]"
    warn "请务必修改 ${ENV_FILE} 中的默认密码和密钥！"
}

# 启动服务
do_start() {
    check_docker
    info "启动服务..."
    cd "$COMPOSE_DIR"
    docker compose up -d
    info "服务已启动"
}

# 停止服务
do_stop() {
    info "停止服务..."
    cd "$COMPOSE_DIR"
    docker compose down
    info "服务已停止"
}

# 重启服务
do_restart() {
    do_stop
    sleep 3
    do_start
}

# 查看状态
do_status() {
    cd "$COMPOSE_DIR"
    docker compose ps
}

# 查看日志
do_logs() {
    cd "$COMPOSE_DIR"
    local service="${1:-}"
    if [ -n "$service" ]; then
        docker compose logs -f --tail 100 "$service"
    else
        docker compose logs -f --tail 50
    fi
}

# 更新镜像
do_update() {
    check_docker
    info "更新镜像..."
    import_images
    info "重启服务..."
    cd "$COMPOSE_DIR"
    docker compose up -d
    info "更新完成"
}

# 卸载
do_uninstall() {
    warn "此操作将停止所有容器并删除数据卷！"
    read -p "确认卸载？输入 YES 继续: " confirm
    if [ "$confirm" != "YES" ]; then
        info "已取消"
        exit 0
    fi
    cd "$COMPOSE_DIR"
    docker compose down -v
    info "已卸载，所有容器和数据卷已删除"
}

# 主入口
case "${1:-install}" in
    install)   do_install ;;
    start)     do_start ;;
    stop)      do_stop ;;
    restart)   do_restart ;;
    status)    do_status ;;
    logs)      do_logs "$2" ;;
    update)    do_update ;;
    uninstall) do_uninstall ;;
    *)
        echo "用法: bash deploy.sh {install|start|stop|restart|status|logs|update|uninstall}"
        echo "  install   - 首次安装"
        echo "  start     - 启动服务"
        echo "  stop      - 停止服务"
        echo "  restart   - 重启服务"
        echo "  status    - 查看状态"
        echo "  logs [svc]- 查看日志（可选指定服务名）"
        echo "  update    - 更新镜像"
        echo "  uninstall - 卸载（删除数据）"
        exit 1
        ;;
esac
DEPLOY_EOF

# WSL 中 Windows 文件系统不支持 chmod，忽略错误
chmod +x "${PACKAGE_DIR}/deploy.sh" 2>/dev/null || true

# 6. 生成 README
echo "[5/5] 生成说明文件..."
cat > "${PACKAGE_DIR}/README.txt" << 'README_EOF'
=============================================================
  OntoMind 部署包
=============================================================

目录结构:
  deploy.sh          - 部署管理脚本
  images.tar         - Docker 镜像包
  create_database.sql - 数据库初始化脚本
  docker/            - Docker Compose 配置
    docker-compose.yml
    .env             - 环境变量（部署前请修改密码！）
    nginx/nginx.conf - Nginx 配置

部署步骤:
  1. 将此目录传输到目标服务器:
     scp -r ontomind-deploy-* user@server:/opt/

  2. 修改配置:
     cd /opt/ontomind-deploy-*
     vi docker/.env          # 修改数据库密码、JWT密钥、LLM API Key 等

  3. 执行安装:
     sudo bash deploy.sh install

  4. 验证:
     sudo bash deploy.sh status
     浏览器访问 http://服务器IP:17386/ontomind

常用命令:
  sudo bash deploy.sh start      # 启动
  sudo bash deploy.sh stop       # 停止
  sudo bash deploy.sh restart    # 重启
  sudo bash deploy.sh status     # 状态
  sudo bash deploy.sh logs       # 查看日志
  sudo bash deploy.sh logs nginx # 查看指定服务日志

更新版本:
  1. 在构建机器重新导出镜像包（替换 images.tar）
  2. 传输到服务器
  3. sudo bash deploy.sh update

注意事项:
  - 首次部署务必修改 .env 中的默认密码和 JWT 密钥
  - 确保 Docker 和 Docker Compose V2 已安装
  - 服务端口: 80(HTTP), 443(HTTPS), 8080(后端), 8000(Agent)
  - 数据存储在 Docker 命名卷中，uninstall 会删除数据
README_EOF

# 压缩
echo ""
echo "压缩部署包..."
cd "${OUTPUT_DIR}"
tar -czf "${PACKAGE_NAME}.tar.gz" "${PACKAGE_NAME}"
PACKAGE_SIZE=$(du -sh "${PACKAGE_NAME}.tar.gz" | cut -f1)

echo ""
echo "=== 导出完成 ==="
echo "部署包: ${OUTPUT_DIR}/${PACKAGE_NAME}.tar.gz"
echo "大小: ${PACKAGE_SIZE}"
echo ""
echo "传输到目标服务器:"
echo "  scp ${OUTPUT_DIR}/${PACKAGE_NAME}.tar.gz user@server:/opt/"
echo ""
echo "在目标服务器上执行:"
echo "  cd /opt && tar -xzf ${PACKAGE_NAME}.tar.gz"
echo "  cd ${PACKAGE_NAME}"
echo "  vi docker/.env   # 修改密码和密钥"
echo "  sudo bash deploy.sh install"
