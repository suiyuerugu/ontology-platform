#!/bin/bash
# =============================================================
# OntoMind Platform Service Manager (Linux/Docker)
# Usage: ./restart.sh [all|docker|docker-dev|infra|stop|logs|status]
# Target: Linux x86_64 + Ubuntu 24.04
# =============================================================

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

COMPOSE_FILE="$SCRIPT_DIR/docker/docker-compose.yml"
COMPOSE_DEV_FILE="$SCRIPT_DIR/docker/docker-compose.dev.yml"
COMPOSE_INFRA_FILE="$SCRIPT_DIR/docker/docker-compose.infra.yml"

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

print_header() {
    echo -e "${BLUE}"
    echo "========================================"
    echo "   OntoMind Platform Service Manager"
    echo "========================================"
    echo -e "${NC}"
}

print_status() {
    echo -e "${GREEN}[OK]${NC} $1"
}

print_warning() {
    echo -e "${YELLOW}[WARN]${NC} $1"
}

print_error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

wait_for_service() {
    local host=$1
    local port=$2
    local name=$3
    local max_wait=${4:-60}
    local waited=0

    echo -n "Waiting for $name on $host:$port ..."
    while ! nc -z "$host" "$port" 2>/dev/null; do
        if [ $waited -ge $max_wait ]; then
            echo -e " ${RED}TIMEOUT${NC}"
            return 1
        fi
        sleep 2
        waited=$((waited + 2))
        echo -n "."
    done
    echo -e " ${GREEN}OK${NC}"
}

start_infra() {
    print_header
    echo "Starting infrastructure (PostgreSQL + Redis + Fuseki)..."

    if [ ! -f "$COMPOSE_INFRA_FILE" ]; then
        print_error "docker-compose.infra.yml not found"
        exit 1
    fi

    docker compose -f "$COMPOSE_INFRA_FILE" up -d

    echo ""
    wait_for_service localhost 5432 "PostgreSQL" 60
    wait_for_service localhost 6379 "Redis" 30
    wait_for_service localhost 3030 "Fuseki" 60

    print_status "Infrastructure ready"
    echo ""
    echo "  PostgreSQL:  localhost:5432"
    echo "  Redis:       localhost:6379"
    echo "  Fuseki:      localhost:3030"
}

stop_infra() {
    echo "Stopping infrastructure..."
    docker compose -f "$COMPOSE_INFRA_FILE" down 2>/dev/null || true
    print_status "Infrastructure stopped"
}

start_docker() {
    print_header
    echo "Starting all services via Docker Compose..."

    if [ ! -f "$COMPOSE_FILE" ]; then
        print_error "docker-compose.yml not found"
        exit 1
    fi

    docker compose -f "$COMPOSE_FILE" up -d

    echo ""
    echo "Waiting for services to be ready..."
    sleep 10

    wait_for_service localhost 80 "Nginx" 120
    wait_for_service localhost 8080 "Backend" 120
    wait_for_service localhost 8000 "Agent" 60

    print_status "All services ready"
    echo ""
    echo "  Frontend:    http://localhost"
    echo "  Backend API: http://localhost:8080"
    echo "  Agent API:   http://localhost:8000"
    echo "  Fuseki UI:   http://localhost:3030"
    echo ""
    echo "  Default login: admin / admin123"
}

start_docker_dev() {
    print_header
    echo "Starting development services..."

    if [ ! -f "$COMPOSE_DEV_FILE" ]; then
        print_error "docker-compose.dev.yml not found"
        exit 1
    fi

    docker compose -f "$COMPOSE_DEV_FILE" up -d

    echo ""
    wait_for_service localhost 5432 "PostgreSQL" 60
    wait_for_service localhost 6379 "Redis" 30

    print_status "Development environment ready"
}

stop_docker() {
    echo "Stopping all Docker services..."
    docker compose -f "$COMPOSE_FILE" down 2>/dev/null || true
    docker compose -f "$COMPOSE_DEV_FILE" down 2>/dev/null || true
    print_status "All services stopped"
}

show_logs() {
    local service=$2
    if [ -n "$service" ]; then
        echo "Showing logs for $service (Ctrl+C to exit)..."
        docker compose -f "$COMPOSE_FILE" logs -f "$service"
    else
        echo "Showing all logs (Ctrl+C to exit)..."
        docker compose -f "$COMPOSE_FILE" logs -f
    fi
}

show_status() {
    print_header
    echo "Service Status:"
    echo ""

    echo "Docker Containers:"
    docker ps --filter "name=ontomind" --format "table {{.Names}}\t{{.Status}}\t{{.Ports}}" 2>/dev/null || echo "No containers running"
    echo ""
}

build_images() {
    print_header
    echo "Building Docker images..."

    docker compose -f "$COMPOSE_FILE" build --no-cache
    print_status "Images built successfully"
}

# Main
case "${1:-all}" in
    infra)
        start_infra
        ;;
    stop-infra)
        stop_infra
        ;;
    docker)
        start_docker
        ;;
    docker-dev)
        start_docker_dev
        ;;
    stop)
        stop_docker
        ;;
    logs)
        show_logs "$@"
        ;;
    status)
        show_status
        ;;
    build)
        build_images
        ;;
    all)
        start_docker
        ;;
    *)
        echo "Usage: $0 {all|infra|stop-infra|docker|docker-dev|stop|logs|status|build}"
        echo ""
        echo "  all         - Start all services via Docker Compose (production)"
        echo "  infra       - Start infrastructure only (PostgreSQL, Redis, Fuseki)"
        echo "  stop-infra  - Stop infrastructure"
        echo "  docker      - Start all services via Docker Compose (production)"
        echo "  docker-dev  - Start development services"
        echo "  stop        - Stop all services"
        echo "  logs [svc]  - Show Docker logs (optional: specific service)"
        echo "  status      - Show service status"
        echo "  build       - Build Docker images"
        exit 1
        ;;
esac
