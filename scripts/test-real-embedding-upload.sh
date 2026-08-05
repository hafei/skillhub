#!/bin/bash
set -e

echo "=== 真实 Embedding 模型 API & PostgreSQL 向量持久化端到端测试 ==="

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
echo "2. 清理物理数据库中已有的测试 Skill 及向量数据..."
CONTAINER_NAME=$(docker ps -q -f name=postgres)
if [ -n "$CONTAINER_NAME" ]; then
  docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
  DELETE FROM skill_embedding WHERE namespace_slug = 'global' AND skill_slug LIKE 'real-embedding%';
  UPDATE skill SET latest_version_id = NULL WHERE slug LIKE 'real-embedding%';
  DELETE FROM skill_file WHERE version_id IN (SELECT sv.id FROM skill_version sv JOIN skill s ON sv.skill_id = s.id WHERE s.slug LIKE 'real-embedding%');
  DELETE FROM security_audit WHERE skill_version_id IN (SELECT sv.id FROM skill_version sv JOIN skill s ON sv.skill_id = s.id WHERE s.slug LIKE 'real-embedding%');
  DELETE FROM skill_version WHERE skill_id IN (SELECT id FROM skill WHERE slug LIKE 'real-embedding%');
  DELETE FROM skill WHERE slug LIKE 'real-embedding%';
  " || true
fi

echo ""
echo "3. 创建第一个基准测试 SkillZip 压缩包..."
TMP_DIR=$(mktemp -d)
mkdir -p "$TMP_DIR/real-skill"

cat << 'EOF' > "$TMP_DIR/real-skill/SKILL.md"
---
name: real-embedding-skill-base
description: A real base demonstration skill for 4096-dimensional vector embedding storage and duplication interception.
version: 1.0.0
---

# Real Embedding Base Demonstration Skill

This is a comprehensive demonstration skill designed to test:
1. Extraction of 32K composite metadata and body text.
2. Real-time REST API invocation of the configured Qwen3-Embedding-8B model.
3. Physical persistence into PostgreSQL skill_embedding table using vector(4096).
4. Duplication interception when uploading identical or highly similar content.
EOF

cd "$TMP_DIR/real-skill"
zip -r "$TMP_DIR/real-skill-1.0.0.zip" . > /dev/null
cd - > /dev/null

echo "4. 上传并发布基准包 [@global/real-embedding-skill-base] ..."
CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

PUBLISH_RESP=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$TMP_DIR/real-skill-1.0.0.zip" \
  -F "visibility=PRIVATE")

echo "基准包发布响应结果: $PUBLISH_RESP"

echo ""
echo "5. 【中文消息校验】：使用 Accept-Language: zh-CN 上传重复包 [@global/real-embedding-skill-dup-zh]..."
mkdir -p "$TMP_DIR/dup-skill-zh"
cat << 'EOF' > "$TMP_DIR/dup-skill-zh/SKILL.md"
---
name: real-embedding-skill-dup-zh
description: A real base demonstration skill for 4096-dimensional vector embedding storage and duplication interception.
version: 1.0.0
---

# Real Embedding Base Demonstration Skill

This is a comprehensive demonstration skill designed to test:
1. Extraction of 32K composite metadata and body text.
2. Real-time REST API invocation of the configured Qwen3-Embedding-8B model.
3. Physical persistence into PostgreSQL skill_embedding table using vector(4096).
4. Duplication interception when uploading identical or highly similar content.
EOF

cd "$TMP_DIR/dup-skill-zh"
zip -r "$TMP_DIR/dup-skill-zh-1.0.0.zip" . > /dev/null
cd - > /dev/null

CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

DUP_RESP_ZH=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Accept-Language: zh-CN" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$TMP_DIR/dup-skill-zh-1.0.0.zip" \
  -F "visibility=PRIVATE")

echo "中文拦截响应结果: $DUP_RESP_ZH"

echo ""
echo "6. 【英文消息校验】：使用 Accept-Language: en-US 上传重复包 [@global/real-embedding-skill-dup-en]..."
mkdir -p "$TMP_DIR/dup-skill-en"
cat << 'EOF' > "$TMP_DIR/dup-skill-en/SKILL.md"
---
name: real-embedding-skill-dup-en
description: A real base demonstration skill for 4096-dimensional vector embedding storage and duplication interception.
version: 1.0.0
---

# Real Embedding Base Demonstration Skill

This is a comprehensive demonstration skill designed to test:
1. Extraction of 32K composite metadata and body text.
2. Real-time REST API invocation of the configured Qwen3-Embedding-8B model.
3. Physical persistence into PostgreSQL skill_embedding table using vector(4096).
4. Duplication interception when uploading identical or highly similar content.
EOF

cd "$TMP_DIR/dup-skill-en"
zip -r "$TMP_DIR/dup-skill-en-1.0.0.zip" . > /dev/null
cd - > /dev/null

CSRF_TOKEN=$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1)

DUP_RESP_EN=$(curl --noproxy "*" -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Accept-Language: en-US" \
  -X POST "$BASE_URL/api/v1/skills/global/publish" \
  -F "file=@$TMP_DIR/dup-skill-en-1.0.0.zip" \
  -F "visibility=PRIVATE")

echo "英文拦截响应结果: $DUP_RESP_EN"

rm -rf "$TMP_DIR"
echo ""
echo "=== 端到端真实测试完成 ==="
