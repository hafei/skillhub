#!/bin/bash
set -e

echo "=== Skill 硬删除级联向量擦除测试 ==="

BASE_URL="http://localhost:8080"
COOKIE_JAR=$(mktemp)

trap 'rm -f "$COOKIE_JAR"' EXIT

echo "1. 登录超级管理员..."
curl --noproxy "*" -s -c "$COOKIE_JAR" "$BASE_URL/api/v1/auth/me" > /dev/null
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Content-Type: application/json" \
  -X POST "$BASE_URL/api/v1/auth/local/login" \
  -d '{"username":"admin","password":"ChangeMe!2026"}' > /dev/null

echo "2. 发布一个新的 Skill [skill-lifecycle-embedding-test] 生成向量行..."
ZIP_PATH=$(mktemp /tmp/lifecycle-test-XXXXXX.zip)
python3 -c "
import zipfile
with zipfile.ZipFile('$ZIP_PATH', 'w') as z:
    z.writestr('SKILL.md', '''---
name: skill-lifecycle-embedding-test
description: Skill for testing complete embedding lifecycle cascading deletion.
version: 1.0.0
---
# Lifecycle Embedding Test
This is a test package for vector deletion.
''')
"
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)
curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$ZIP_PATH" \
  -F "visibility=PUBLIC" > /dev/null
rm -f "$ZIP_PATH"

echo "3. 检查物理数据库中 skill_embedding 物理表（发布后）："
CONTAINER_NAME=$(docker ps -q -f name=postgres)
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT id, skill_id, namespace_slug, skill_slug FROM skill_embedding WHERE skill_slug = 'skill-lifecycle-embedding-test';
  "
fi

echo "4. 调用硬删除接口 DELETE /api/v1/skills/global/skill-lifecycle-embedding-test ..."
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

DELETE_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -X DELETE "$BASE_URL/api/v1/skills/global/skill-lifecycle-embedding-test")

echo "删除响应: $DELETE_RESP"

echo ""
echo "5. 检查物理数据库中 skill_embedding 记录（硬删除后是否被关联级联物理清除）："
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT id, skill_id, namespace_slug, skill_slug FROM skill_embedding WHERE skill_slug = 'skill-lifecycle-embedding-test';
  "
fi

echo ""
echo "=== Skill 硬删除级联向量擦除测试完成 ==="
