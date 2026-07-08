#!/bin/bash
# =============================================================
# OntoMind 数据恢复脚本
# 用法: ./restore.sh <backup_file.tar.gz>
# =============================================================

set -e

BACKUP_FILE="$1"

if [ -z "$BACKUP_FILE" ] || [ ! -f "$BACKUP_FILE" ]; then
    echo "用法: ./restore.sh <backup_file.tar.gz>"
    echo ""
    echo "可用备份:"
    ls -lh ./backups/*.tar.gz 2>/dev/null || echo "  (无)"
    exit 1
fi

RESTORE_DIR=$(mktemp -d)
tar -xzf "$BACKUP_FILE" -C "$RESTORE_DIR"
BACKUP_SUBDIR=$(ls "$RESTORE_DIR")

echo "=========================================="
echo "OntoMind 数据恢复"
echo "备份文件: $BACKUP_FILE"
echo "=========================================="

# 1. 恢复 PostgreSQL
echo ""
echo "[1/4] 恢复 PostgreSQL 数据库..."
if [ -f "${RESTORE_DIR}/${BACKUP_SUBDIR}/database.sql" ]; then
    cat "${RESTORE_DIR}/${BACKUP_SUBDIR}/database.sql" | docker exec -i ontomind-postgres psql -U ontomind ontomind
    echo "✓ 数据库恢复完成"
else
    echo "⚠ 未找到数据库备份文件"
fi

# 2. 恢复 Redis
echo ""
echo "[2/4] 恢复 Redis 数据..."
if [ -f "${RESTORE_DIR}/${BACKUP_SUBDIR}/redis.rdb" ]; then
    docker cp "${RESTORE_DIR}/${BACKUP_SUBDIR}/redis.rdb" ontomind-redis:/data/dump.rdb
    echo "✓ Redis 恢复完成（需重启 Redis 容器生效）"
else
    echo "⚠ 未找到 Redis 备份文件"
fi

# 3. 恢复上传文件
echo ""
echo "[3/4] 恢复上传文件..."
if [ -d "${RESTORE_DIR}/${BACKUP_SUBDIR}/storage" ]; then
    docker cp "${RESTORE_DIR}/${BACKUP_SUBDIR}/storage/." ontomind-server:/app/storage/
    echo "✓ 文件恢复完成"
else
    echo "⚠ 未找到文件备份"
fi

# 4. 恢复 TDB2
echo ""
echo "[4/4] 恢复 TDB2 数据..."
if [ -d "${RESTORE_DIR}/${BACKUP_SUBDIR}/tdb2" ]; then
    docker cp "${RESTORE_DIR}/${BACKUP_SUBDIR}/tdb2/." ontomind-server:/app/tdb2/
    echo "✓ TDB2 恢复完成"
else
    echo "⚠ 未找到 TDB2 备份"
fi

# 清理
rm -rf "$RESTORE_DIR"

echo ""
echo "=========================================="
echo "恢复完成！建议重启所有服务："
echo "  docker compose -f docker/docker-compose.yml restart"
echo "=========================================="
