#!/bin/bash
set -e

echo "=== 真实存量 Skill 批量向量化刷新测试 ==="

BASE_URL="http://localhost:8080"
COOKIE_JAR=$(mktemp)

trap 'rm -f "$COOKIE_JAR"' EXIT

echo "1. 初始化获取 CSRF Token 并使用超级管理员 (admin / ChangeMe!2026) 登录..."
curl --noproxy "*" -s -c "$COOKIE_JAR" "$BASE_URL/api/v1/auth/me" > /dev/null
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

LOGIN_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Content-Type: application/json" \
  -X POST "$BASE_URL/api/v1/auth/local/login" \
  -d '{"username":"admin","password":"ChangeMe!2026"}')

echo "超级管理员登录完成"

echo ""
echo "2. 手动通过 Admin API 触发存量 Skill 批量刷新向量化 [POST /api/v1/admin/similarity/reindex] ..."
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

REINDEX_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -X POST "$BASE_URL/api/v1/admin/similarity/reindex?batchSize=50")

echo "批量刷新接口返回: $REINDEX_RESP"

echo ""
echo "3. 检查 PostgreSQL 数据库中 skill_embedding 物理表所有被刷新的存量向量数据..."
CONTAINER_NAME=$(docker ps -q -f name=postgres)
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT 
      id, 
      skill_id, 
      skill_version_id, 
      namespace_slug, 
      skill_slug, 
      embedding_model, 
      created_at 
  FROM skill_embedding;
  "
fi

echo ""
echo "=== 存量 Skill 批量向量化刷新测试完成 ==="
