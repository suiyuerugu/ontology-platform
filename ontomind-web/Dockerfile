# =============================================================
# OntoMind Web - Frontend Dockerfile
# Multi-stage build: npm build -> Nginx serve
# Target: Linux x86_64 + Ubuntu 24.04
# =============================================================

# ---- Stage 1: Node.js Build ----
FROM node:20-alpine AS builder

WORKDIR /build

# Copy package files first for caching
COPY package.json package-lock.json* ./

# Install dependencies with mirror (use npm install for flexibility)
RUN npm install --registry=https://registry.npmmirror.com

# Copy source and build
COPY . .

# Build arguments for environment variables (optional)
ARG VITE_API_BASE_URL=/ontomind/api/v1
ARG VITE_AGENT_URL=/ontomind/agent

ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
ENV VITE_AGENT_URL=${VITE_AGENT_URL}

RUN npm run build

# ---- Stage 2: Nginx Runtime ----
FROM nginx:1.25-alpine

LABEL maintainer="OntoMind Team"
LABEL description="OntoMind Platform - Frontend"
LABEL version="1.0.0"

# Install curl for health check
RUN apk add --no-cache curl

# Copy built assets
COPY --from=builder /build/dist /usr/share/nginx/html

# Create non-root user setup
RUN chown -R nginx:nginx /usr/share/nginx/html && \
    chown -R nginx:nginx /var/cache/nginx && \
    chown -R nginx:nginx /var/log/nginx && \
    touch /var/run/nginx.pid && \
    chown -R nginx:nginx /var/run/nginx.pid

# Health Check
HEALTHCHECK --interval=30s --timeout=5s --retries=3 \
    CMD curl -f http://localhost/health || exit 1

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
