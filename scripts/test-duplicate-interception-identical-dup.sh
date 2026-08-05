#!/bin/bash
set -e

echo "=== 上传完全重复的新 Skill 触发 95%+ 拦截及中文报错测试 ==="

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

echo "2. 制作一个全新的包名 automation-workflows-test-dup，但正文与 automation-workflows 100% 完全相同的重复包..."
ZIP_PATH=$(mktemp /tmp/automation-workflows-identical-dup-XXXXXX.zip)

python3 -c "
import zipfile
with zipfile.ZipFile('$ZIP_PATH', 'w') as z:
    z.writestr('SKILL.md', '''---
name: automation-workflows-test-dup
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

echo "3. 包含 Accept-Language: zh-CN 上传完全相同的技能包..."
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
echo "4. 查看 backend 日志 .dev/server.log 中刚才打出的 [SimilarityCheck] 诊断日志..."
grep "\[SimilarityCheck\]" /Users/sean/repos/skillhub/.dev/server.log | tail -n 5 || true

echo ""
echo "=== 测试完成 ==="
