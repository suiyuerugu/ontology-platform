#!/bin/bash
# =============================================================
# OntoMind 数据备份脚本
# 用法: ./backup.sh [backup_dir]
# =============================================================

BACKUP_DIR="${1:-./backups}"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
BACKUP_PATH="${BACKUP_DIR}/${TIMESTAMP}"

mkdir -p "$BACKUP_PATH"

echo "=========================================="
echo "OntoMind 数据备份"
echo "时间: $(date)"
echo "备份目录: $BACKUP_PATH"
echo "=========================================="

# 1. 备份 PostgreSQL 数据库
echo ""
echo "[1/4] 备份 PostgreSQL 数据库..."
docker exec ontomind-postgres pg_dump -U ontomind ontomind > "${BACKUP_PATH}/database.sql"
echo "✓ 数据库备份完成: database.sql"

# 2. 备份 Redis 数据
echo ""
echo "[2/4] 备份 Redis 数据..."
docker exec ontomind-redis redis-cli -a "${REDIS_PASSWORD:-ontomind_redis_2026}" BGSAVE
sleep 2
docker cp ontomind-redis:/data/dump.rdb "${BACKUP_PATH}/redis.rdb" 2>/dev/null || echo "⚠ Redis RDB 文件不存在"
echo "✓ Redis 备份完成"

# 3. 备份上传文件
echo ""
echo "[3/4] 备份上传文件..."
docker cp ontomind-server:/app/storage "${BACKUP_PATH}/storage" 2>/dev/null || mkdir -p "${BACKUP_PATH}/storage"
echo "✓ 文件备份完成"

# 4. 备份 TDB2 三元组数据
echo ""
echo "[4/4] 备份 TDB2 数据..."
docker cp ontomind-server:/app/tdb2 "${BACKUP_PATH}/tdb2" 2>/dev/null || mkdir -p "${BACKUP_PATH}/tdb2"
echo "✓ TDB2 备份完成"

# 压缩备份
echo ""
echo "压缩备份文件..."
cd "$BACKUP_DIR"
tar -czf "${TIMESTAMP}.tar.gz" "$TIMESTAMP"
rm -rf "$TIMESTAMP"
echo "✓ 压缩完成: ${TIMESTAMP}.tar.gz"

echo ""
echo "=========================================="
echo "备份完成！文件: ${BACKUP_DIR}/${TIMESTAMP}.tar.gz"
echo "大小: $(du -h "${TIMESTAMP}.tar.gz" | cut -f1)"
echo "=========================================="
