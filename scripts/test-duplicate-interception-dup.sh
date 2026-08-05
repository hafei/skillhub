#!/bin/bash
set -e

echo "=== 重复技能拦截与相似度日志输出测试 ==="

BASE_URL="http://localhost:8080"
COOKIE_JAR=$(mktemp)

trap 'rm -f "$COOKIE_JAR"' EXIT

echo "1. 初始化登录超级管理员..."
curl --noproxy "*" -s -c "$COOKIE_JAR" "$BASE_URL/api/v1/auth/me" > /dev/null
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Content-Type: application/json" \
  -X POST "$BASE_URL/api/v1/auth/local/login" \
  -d '{"username":"admin","password":"ChangeMe!2026"}' > /dev/null

echo "超级管理员登录完成"

echo ""
echo "2. 制作一个与 automation-workflows 极其相似的重复包 automation-workflows-dup.zip ..."
ZIP_PATH=$(mktemp /tmp/automation-workflows-dup-XXXXXX.zip)

python3 -c "
import zipfile
with zipfile.ZipFile('$ZIP_PATH', 'w') as z:
    z.writestr('SKILL.md', '''---
name: automation-workflows-dup
description: Automation Workflows for CI/CD and Task Automation (Duplicate)
version: 1.0.0
---

# Automation Workflows (Duplicate)

This skill package provides enterprise-grade automation workflows for continuous integration, continuous deployment, and automated task execution.

## Features
- CI/CD pipeline automation
- Multi-step workflow orchestration
- Automated release management
''')
"

echo "3. 上传重复 Skill 包并检查拦截 API 响应..."
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

UPLOAD_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Accept-Language: zh-CN" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$ZIP_PATH" \
  -F "visibility=PUBLIC")

echo "上传响应: $UPLOAD_RESP"
rm -f "$ZIP_PATH"

echo ""
echo "4. 查看 backend 日志 .dev/server.log 中刚才打出的 [SimilarityCheck] 诊断日志..."
grep "\[SimilarityCheck\]" /Users/sean/repos/skillhub/.dev/server.log | tail -n 5 || true

echo ""
echo "=== 重复技能拦截与相似度日志输出测试完成 ==="
