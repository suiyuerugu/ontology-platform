# =============================================================
# OntoMind Agent - Python Service Dockerfile
# Target: Linux x86_64 + Debian Bookworm
# =============================================================

FROM python:3.11-slim-bookworm

LABEL maintainer="OntoMind Team"
LABEL description="OntoMind Platform - Python Agent"
LABEL version="1.0.0"

# Configure China apt mirror for faster downloads
RUN sed -i 's/deb.debian.org/mirrors.aliyun.com/g' /etc/apt/sources.list.d/debian.sources

# Install system dependencies
RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libpq-dev \
    curl \
    git \
    unzip \
    && rm -rf /var/lib/apt/lists/* \
    && apt-get clean

# Install uv via pip (more reliable in China)
RUN pip install --no-cache-dir uv -i https://pypi.tuna.tsinghua.edu.cn/simple --trusted-host pypi.tuna.tsinghua.edu.cn && uv --version

# Hermes CLI installation (optional, controlled by build arg)
# Use custom install script with Gitee mirror. Requires Python >= 3.11.
ARG INSTALL_HERMES=false
ARG HERMES_API_KEY=""
ARG HERMES_API_BASE="https://api.openai.com/v1"
ARG HERMES_MODEL="gpt-4o-mini"

# Copy install script
COPY ontomind-agent/scripts/install-hermes.sh /tmp/install-hermes.sh

RUN if [ "$INSTALL_HERMES" = "true" ]; then \
        echo "Installing Hermes CLI via Gitee mirror..." && \
        chmod +x /tmp/install-hermes.sh && \
        bash /tmp/install-hermes.sh && \
        rm /tmp/install-hermes.sh && \
        mkdir -p /root/.hermes && \
        echo "model:" > /root/.hermes/config.yaml && \
        echo "  provider: openai" >> /root/.hermes/config.yaml && \
        echo "  model: ${HERMES_MODEL}" >> /root/.hermes/config.yaml && \
        echo "  api_key: \${HERMES_API_KEY}" >> /root/.hermes/config.yaml && \
        echo "  base_url: \${HERMES_API_BASE}" >> /root/.hermes/config.yaml && \
        echo "" >> /root/.hermes/config.yaml && \
        echo "mcpServers:" >> /root/.hermes/config.yaml && \
        echo "  ontomind-kb:" >> /root/.hermes/config.yaml && \
        echo "    type: http" >> /root/.hermes/config.yaml && \
        echo "    url: http://ontomind-server:8080/mcp" >> /root/.hermes/config.yaml && \
        echo "    description: \"OntoMind 本体知识库\"" >> /root/.hermes/config.yaml && \
        echo "    timeout: 30000" >> /root/.hermes/config.yaml && \
        echo "" >> /root/.hermes/config.yaml && \
        echo "max_turns: 90" >> /root/.hermes/config.yaml && \
        echo "Hermes config template created"; \
    else \
        echo "Hermes installation skipped (set --build-arg INSTALL_HERMES=true to enable)"; \
        rm -f /tmp/install-hermes.sh; \
    fi

# Create non-root user with home directory
RUN groupadd -r ontomind && useradd -r -g ontomind -m -d /home/ontomind ontomind && \
    mkdir -p /home/ontomind/.hermes && chown -R ontomind:ontomind /home/ontomind

# Fix Hermes agent permissions: make root-owned directories readable by ontomind user
# Hermes is installed in editable mode at /root/.hermes/hermes-agent/
RUN if [ -d /root/.hermes ]; then chmod 755 /root/ && chmod -R 755 /root/.hermes/ ; fi

# Copy ontomind-kb skill into Hermes skills directory
# This skill enables Hermes to access OntoMind knowledge base via MCP
COPY --chown=ontomind:ontomind docs/hermes-skill/ontomind-kb/ /home/ontomind/.local/share/hermes/skills/ontomind-kb/

WORKDIR /app

# Copy requirements first for caching
COPY ontomind-agent/requirements.txt .

# Install Python dependencies with China mirror
RUN uv pip install --system -r requirements.txt \
    -i https://pypi.tuna.tsinghua.edu.cn/simple \
    --trusted-host pypi.tuna.tsinghua.edu.cn

# Copy source code
COPY --chown=ontomind:ontomind ontomind-agent/ .

# Create necessary directories
RUN mkdir -p /app/logs && chown -R ontomind:ontomind /app

USER ontomind

# Environment variables
ENV PYTHONDONTWRITEBYTECODE=1
ENV PYTHONUNBUFFERED=1
ENV TZ=Asia/Shanghai

# Health Check
HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:8000/health || exit 1

EXPOSE 8000

# Production command
CMD ["uvicorn", "src.ontomind_agent.main:app", \
     "--host", "0.0.0.0", \
     "--port", "8000", \
     "--timeout-keep-alive", "900"]
