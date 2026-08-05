#!/bin/bash
set -e

echo "=== 拦截无残余向量记录硬核物理验证 ==="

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

CONTAINER_NAME=$(docker ps -q -f name=postgres)

echo ""
echo "2. 上传阻断拦截【前】，物理数据库中 skill_embedding 的记录数与最大 ID："
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT COUNT(*) AS total_count, MAX(id) AS max_id FROM skill_embedding;
  "
fi

echo ""
echo "3. 上传与 automation-workflows 99% 重复的新包 automation-workflows-intercept-test..."
ZIP_PATH=$(mktemp /tmp/intercept-test-XXXXXX.zip)

python3 -c "
import zipfile
with zipfile.ZipFile('$ZIP_PATH', 'w') as z:
    z.writestr('SKILL.md', '''---
name: automation-workflows-intercept-test
description: Automation Workflows for CI/CD and Task Automation
version: 1.0.0
---

# Automation Workflows

This skill package provides enterprise-grade automation workflows for continuous integration, continuous deployment, and automated task execution.

## Features
- CI/CD pipeline automation
- Multi-step workflow orchestration
- Automated release management
''')
"

CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

UPLOAD_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Accept-Language: zh-CN" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$ZIP_PATH" \
  -F "visibility=PUBLIC")

echo "上传响应结果: $UPLOAD_RESP"
rm -f "$ZIP_PATH"

echo ""
echo "4. 上传阻断拦截【后】，物理数据库中 skill_embedding 的记录数与最大 ID："
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT COUNT(*) AS total_count, MAX(id) AS max_id FROM skill_embedding;
  "
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  SELECT id, skill_id, skill_version_id, namespace_slug, skill_slug FROM skill_embedding WHERE skill_slug LIKE '%intercept-test%';
  "
fi

echo ""
echo "=== 验证完成 ==="
