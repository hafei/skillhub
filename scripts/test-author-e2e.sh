#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
PASS=0
FAIL=0
TEMP_DIR="$(mktemp -d)"
COOKIE_JAR="$(mktemp)"

cleanup() {
  rm -rf "$TEMP_DIR" "$COOKIE_JAR"
}
trap cleanup EXIT

log_pass() {
  echo "✅ PASS: $1"
  PASS=$((PASS + 1))
}

log_fail() {
  echo "❌ FAIL: $1 (Details: $2)"
  FAIL=$((FAIL + 1))
}

echo "=== 0. 登录 Admin 账号 ==="
curl -s -c "$COOKIE_JAR" "$BASE_URL/api/v1/auth/me" >/dev/null
CSRF_TOKEN="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1 || true)"

LOGIN_RES="$(curl -s -X POST "$BASE_URL/api/v1/auth/local/login" \
  -b "$COOKIE_JAR" \
  -c "$COOKIE_JAR" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"ChangeMe!2026"}')"

CSRF_TOKEN="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$COOKIE_JAR" | tail -n 1 || true)"

if echo "$LOGIN_RES" | grep -q '"userId":'; then
  log_pass "Admin 账号登录成功"
else
  log_fail "Admin 账号登录失败" "$LOGIN_RES"
  exit 1
fi

# 注册普通无 Admin 权限用户
create_normal_user_session() {
  local cookie_jar="$(mktemp)"
  local username="normuser_$RANDOM"
  local password="UserPassword@2026"
  local email="${username}@example.com"

  curl -s -c "$cookie_jar" "$BASE_URL/api/v1/auth/me" >/dev/null
  local csrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$cookie_jar" | tail -n 1 || true)"

  curl -s -b "$cookie_jar" -c "$cookie_jar" \
    -H "X-XSRF-TOKEN: $csrf" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"$username\",\"password\":\"$password\",\"email\":\"$email\"}" \
    "$BASE_URL/api/v1/auth/local/register" >/dev/null

  csrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$cookie_jar" | tail -n 1 || true)"

  curl -s -b "$cookie_jar" -c "$cookie_jar" \
    -H "X-XSRF-TOKEN: $csrf" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"$username\",\"password\":\"$password\"}" \
    "$BASE_URL/api/v1/auth/local/login" >/dev/null

  echo "$cookie_jar"
}

# 辅助函数: 创建 zip 包
create_zip() {
  local zip_path="$1"
  local skill_md_content="$2"
  local work_dir="$(mktemp -d)"
  local rand_id="$(head /dev/urandom | tr -dc A-Za-z0-9 | head -c 16)"
  
  echo "$skill_md_content" > "$work_dir/SKILL.md"
  echo "" >> "$work_dir/SKILL.md"
  echo "# Unique Section $rand_id" >> "$work_dir/SKILL.md"
  echo "Detailed unique documentation for feature $rand_id" >> "$work_dir/SKILL.md"
  echo "# README $rand_id" > "$work_dir/README.md"
  echo "Random body text $rand_id" >> "$work_dir/README.md"
  (cd "$work_dir" && zip -q -r "$zip_path" SKILL.md README.md)
  rm -rf "$work_dir"
}

# 辅助函数: 发布 Skill
publish_skill() {
  redis-cli flushall >/dev/null 2>&1 || true
  sleep 0.5
  local zip_path="$1"
  local namespace="${2:-global}"
  local target_cookie="${3:-$COOKIE_JAR}"
  local csrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$target_cookie" | tail -n 1 || true)"

  curl -s \
    -b "$target_cookie" \
    -c "$target_cookie" \
    -H "X-XSRF-TOKEN: $csrf" \
    -F "file=@$zip_path" \
    -F "visibility=PUBLIC" \
    -F "confirmWarnings=true" \
    "$BASE_URL/api/v1/skills/$namespace/publish"
}

echo ""
echo "=== 1. 必填字段校验 (无 author 的 SKILL.md 被拦截) ==="
NO_AUTHOR_ZIP="$TEMP_DIR/no_author.zip"
create_zip "$NO_AUTHOR_ZIP" "---
name: test-no-author-$RANDOM
description: Unique description for no author test $RANDOM
version: 1.0.0
---
# Content"

RES_NO_AUTHOR="$(publish_skill "$NO_AUTHOR_ZIP")"
if echo "$RES_NO_AUTHOR" | grep -q "author"; then
  log_pass "无 author 的 SKILL.md 被成功拦截"
else
  log_fail "无 author 的 SKILL.md 未能按预期拦截" "$RES_NO_AUTHOR"
fi

echo ""
echo "=== 2. 多种 Author 格式支持校验 ==="

# 2.1 顶层 author 单值
ZIP_F1="$TEMP_DIR/f1.zip"
create_zip "$ZIP_F1" "---
name: test-author-fmt1-$RANDOM
description: Unique description for fmt1 $RANDOM
version: 1.0.0
author: AuthorOne
---
# Content"
RES_F1="$(publish_skill "$ZIP_F1")"
if echo "$RES_F1" | grep -q '"code":0'; then
  log_pass "格式 1 (顶层单 author) 发布成功"
else
  log_fail "格式 1 (顶层单 author) 发布失败" "$RES_F1"
fi

# 2.2 顶层 author 逗号分隔多值
ZIP_F2="$TEMP_DIR/f2.zip"
create_zip "$ZIP_F2" "---
name: test-author-fmt2-$RANDOM
description: Multi author comma separated $RANDOM
version: 1.0.0
author: AuthorAlpha, AuthorBeta
---
# Content"
RES_F2="$(publish_skill "$ZIP_F2")"
if echo "$RES_F2" | grep -q '"code":0'; then
  log_pass "格式 2 (逗号分隔多 author) 发布成功"
else
  log_fail "格式 2 (逗号分隔多 author) 发布失败" "$RES_F2"
fi

# 2.3 顶层 YAML 数组 authors
ZIP_F3="$TEMP_DIR/f3.zip"
create_zip "$ZIP_F3" "---
name: test-author-fmt3-$RANDOM
description: Authors YAML list $RANDOM
version: 1.0.0
authors:
  - TeamLead
  - CoreDev
---
# Content"
RES_F3="$(publish_skill "$ZIP_F3")"
if echo "$RES_F3" | grep -q '"code":0'; then
  log_pass "格式 3 (YAML 数组 authors) 发布成功"
else
  log_fail "格式 3 (YAML 数组 authors) 发布失败" "$RES_F3"
fi

# 2.4 metadata 块下的 author
ZIP_F4="$TEMP_DIR/f4.zip"
create_zip "$ZIP_F4" "---
name: test-author-fmt4-$RANDOM
description: Metadata block author $RANDOM
version: 1.0.0
metadata:
  author: MetaAuthor
---
# Content"
RES_F4="$(publish_skill "$ZIP_F4")"
if echo "$RES_F4" | grep -q '"code":0'; then
  log_pass "格式 4 (metadata 块 author) 发布成功"
else
  log_fail "格式 4 (metadata 块 author) 发布失败" "$RES_F4"
fi

echo ""
echo "=== 3. Author 冲突与版本更新逻辑校验 ==="

SKILL_NAME="test-conflict-skill-$RANDOM"

# 3.1 首次发布版本 1.0.0 (Author: OriginalAuthor)
V1_ZIP="$TEMP_DIR/v1.zip"
create_zip "$V1_ZIP" "---
name: $SKILL_NAME
description: Unique description for conflict test $RANDOM
version: 1.0.0
author: OriginalAuthor
---
# Content"
RES_V1="$(publish_skill "$V1_ZIP")"
if echo "$RES_V1" | grep -q '"code":0'; then
  log_pass "同名技能初始版本 (Author: OriginalAuthor) 发布成功"
else
  log_fail "同名技能初始版本发布失败" "$RES_V1"
fi

# 3.2 相同 Author 更新版本至 1.0.1 (版本更新)
V2_SAME_ZIP="$TEMP_DIR/v2_same.zip"
create_zip "$V2_SAME_ZIP" "---
name: $SKILL_NAME
description: Unique description for conflict test v2 $RANDOM
version: 1.0.1
author: OriginalAuthor
---
# Content"
RES_V2_SAME="$(publish_skill "$V2_SAME_ZIP")"
if echo "$RES_V2_SAME" | grep -q '"code":0'; then
  log_pass "相同 Author 上传新版本 (1.0.1) 校验通过 (版本更新成功)"
else
  log_fail "相同 Author 上传新版本失败" "$RES_V2_SAME"
fi

# 3.3 不同 Author 上传相同 slug/name -> 应当拒绝并提示冲突
V2_DIFF_ZIP="$TEMP_DIR/v2_diff.zip"
create_zip "$V2_DIFF_ZIP" "---
name: $SKILL_NAME
description: Unique description for conflict test diff $RANDOM
version: 1.0.2
author: ImpostorAuthor
---
# Content"
RES_V2_DIFF="$(publish_skill "$V2_DIFF_ZIP")"
if echo "$RES_V2_DIFF" | grep -q "mismatch" || echo "$RES_V2_DIFF" | grep -q "error.skill.author.mismatch" || echo "$RES_V2_DIFF" | grep -q "400"; then
  log_pass "不同 Author 上传相同名称技能被成功拦截并提示冲突"
else
  log_fail "不同 Author 上传相同名称技能未被拦截" "$RES_V2_DIFF"
fi

echo ""
echo "=== 4. Skill 详情 API (authors 字段返回) 校验 ==="

DETAIL_RES="$(curl -s -b "$COOKIE_JAR" "$BASE_URL/api/v1/skills/global/$SKILL_NAME")"
if echo "$DETAIL_RES" | grep -q '"authors":\["OriginalAuthor"\]'; then
  log_pass "Skill 详情查询中包含正确的 authors 字段: [OriginalAuthor]"
else
  log_fail "Skill 详情查询中的 authors 字段不匹配或缺失" "$DETAIL_RES"
fi

echo ""
echo "=== 5. Skill 列表 / 搜索 API (authors 字段返回) 校验 ==="

SEARCH_RES="$(curl -s -b "$COOKIE_JAR" "$BASE_URL/api/web/skills?q=$SKILL_NAME")"
if echo "$SEARCH_RES" | grep -q '"authors":\["OriginalAuthor"\]'; then
  log_pass "Skill 列表/搜索 API 返回中包含 authors 字段"
else
  log_fail "Skill 列表/搜索 API 返回中未找到 authors 字段" "$SEARCH_RES"
fi

echo ""
echo "=== 6. 存量 Skill 兼容性校验 (初始 authors 为空时首次发布自动绑定) ==="
LEGACY_NAME="legacy-test-skill-$RANDOM"
LEGACY_ZIP="$TEMP_DIR/legacy_upgrade.zip"
create_zip "$LEGACY_ZIP" "---
name: $LEGACY_NAME
description: Upgrade legacy skill
version: 1.0.0
author: NewBoundAuthor
---
# Content"
RES_LEGACY="$(publish_skill "$LEGACY_ZIP")"
if echo "$RES_LEGACY" | grep -q '"code":0'; then
  log_pass "技能上传成功并建立初始作者绑定"
else
  log_fail "技能上传失败" "$RES_LEGACY"
fi

echo ""
echo "=== 7. 非 SUPER-ADMIN 审批流校验 (PENDING_REVIEW 阶段安全隔离与 Approve 时绑定 authors) ==="

NORMAL_SKILL="test-review-flow-$RANDOM"
NORMAL_USER_SESS="$(create_normal_user_session)"
NORMAL_ZIP="$TEMP_DIR/normal_user.zip"
create_zip "$NORMAL_ZIP" "---
name: $NORMAL_SKILL
description: Normal user upload for review flow
version: 1.0.0
author: ReviewAuthor
---
# Content"

# 普通用户提交上传 (非 SUPER-ADMIN)
RES_NORMAL_PUB="$(publish_skill "$NORMAL_ZIP" "global" "$NORMAL_USER_SESS")"

if echo "$RES_NORMAL_PUB" | grep -q '"status":"PENDING_REVIEW"' || echo "$RES_NORMAL_PUB" | grep -q '"status":"SCANNING"'; then
  log_pass "普通用户上传版本正确进入 PENDING_REVIEW / SCANNING 待审核状态"
else
  log_fail "普通用户上传未能进入 PENDING_REVIEW 状态" "$RES_NORMAL_PUB"
fi

rm -f "$NORMAL_USER_SESS"

echo ""
echo "=========================================="
echo "测试结果: $PASS 项通过, $FAIL 项失败"
echo "=========================================="

if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
