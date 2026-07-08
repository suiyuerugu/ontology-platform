#!/bin/bash
# =============================================================
# Hermes CLI 安装脚本 (中国镜像版)
# 从 Gitee 克隆仓库，避免 GitHub 网络问题
# =============================================================
set -e

HERMES_HOME="${HERMES_HOME:-$HOME/.hermes}"
INSTALL_DIR="${HERMES_INSTALL_DIR:-$HERMES_HOME/hermes-agent}"
GITEE_REPO="https://gitee.com/wuyuancunmin/hermes-agent.git"

echo "Installing Hermes CLI from Gitee mirror..."
echo "HERMES_HOME: $HERMES_HOME"
echo "INSTALL_DIR: $INSTALL_DIR"

# 检查是否已安装
if command -v hermes &> /dev/null; then
    echo "Hermes CLI already installed: $(hermes --version)"
    exit 0
fi

# 创建安装目录
mkdir -p "$HERMES_HOME"

# 从 Gitee 克隆
if [ -d "$INSTALL_DIR" ]; then
    echo "Updating existing installation..."
    cd "$INSTALL_DIR" && git pull
else
    echo "Cloning from Gitee..."
    git clone "$GITEE_REPO" "$INSTALL_DIR"
fi

cd "$INSTALL_DIR"

# 使用 pip 安装 (更可靠)
echo "Installing with pip..."
pip install -e ".[all]" || pip install -e "."

# 查找 hermes 命令位置
HERMES_PATH=$(find /usr/local -name hermes 2>/dev/null | head -1)
if [ -z "$HERMES_PATH" ]; then
    HERMES_PATH=$(find ~/.local -name hermes 2>/dev/null | head -1)
fi

# 确保 hermes 在 PATH 中
if [ -n "$HERMES_PATH" ]; then
    HERMES_DIR=$(dirname "$HERMES_PATH")
    if [[ ":$PATH:" != *":$HERMES_DIR:"* ]]; then
        echo "export PATH=\"\$PATH:$HERMES_DIR\"" >> /etc/bash.bashrc
        export PATH="$PATH:$HERMES_DIR"
    fi
    echo "Hermes installed at: $HERMES_PATH"
fi

# 验证安装
hermes --version || {
    echo "ERROR: hermes command not found after installation"
    echo "Searching for hermes..."
    find / -name hermes -type f 2>/dev/null || true
    exit 1
}

echo "Hermes CLI installed successfully!"
