#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
PASS=0
FAIL=0
TEMP_DIR="$(mktemp -d)"
ADMIN_COOKIE="$(mktemp)"

cleanup() {
  rm -rf "$TEMP_DIR" "$ADMIN_COOKIE"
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

clear_ratelimit() {
  docker exec -i skillhub-redis-1 sh -c 'redis-cli keys "ratelimit:*" | xargs -r redis-cli del' >/dev/null 2>&1 || true
}

echo "=== 0. 准备 Admin 身份 ==="
clear_ratelimit
docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -c "DELETE FROM skill_embedding;" >/dev/null 2>&1 || true

# 登录 Admin 账号
curl -s -c "$ADMIN_COOKIE" "$BASE_URL/api/v1/auth/me" >/dev/null
CSRF_TOKEN="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$ADMIN_COOKIE" | tail -n 1 || true)"
LOGIN_RES="$(curl -s -X POST "$BASE_URL/api/v1/auth/local/login" \
  -b "$ADMIN_COOKIE" \
  -c "$ADMIN_COOKIE" \
  -H "X-XSRF-TOKEN: $CSRF_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"ChangeMe!2026"}')"

if echo "$LOGIN_RES" | grep -q '"userId":'; then
  log_pass "Admin 账号登录成功"
else
  log_fail "Admin 账号登录失败" "$LOGIN_RES"
  exit 1
fi

create_normal_user_cookie() {
  clear_ratelimit
  sleep 0.2
  local user_cookie="$(mktemp)"
  local uname="normuser_$RANDOM"
  local pwd="UserPassword@2026"

  curl -s -c "$user_cookie" "$BASE_URL/api/v1/auth/me" >/dev/null
  local csrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$user_cookie" | tail -n 1 || true)"

  curl -s -b "$user_cookie" -c "$user_cookie" \
    -H "X-XSRF-TOKEN: $csrf" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"$uname\",\"password\":\"$pwd\",\"email\":\"${uname}@example.com\"}" \
    "$BASE_URL/api/v1/auth/local/register" >/dev/null

  echo "$user_cookie"
}

create_zip() {
  local zip_path="$1"
  local name="$2"
  local desc="$3"
  local author="$4"
  local topic_text="$5"
  local work_dir="$(mktemp -d)"
  local rand_id="$(head /dev/urandom | tr -dc A-Za-z0-9 | head -c 24)"
  
  cat <<EOF > "$work_dir/SKILL.md"
---
name: $name
description: $desc
version: 1.0.0
author: $author
---
# Topic Overview ($rand_id)
$topic_text Unique seed: $rand_id
EOF
  (cd "$work_dir" && zip -q -r "$zip_path" SKILL.md)
  rm -rf "$work_dir"
}

publish_skill_with_cookie() {
  clear_ratelimit
  sleep 0.3
  local zip_path="$1"
  local user_cookie="$2"
  local csrf="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$user_cookie" | tail -n 1 || true)"

  curl -s \
    -b "$user_cookie" \
    -c "$user_cookie" \
    -H "X-XSRF-TOKEN: $csrf" \
    -F "file=@$zip_path" \
    -F "visibility=PUBLIC" \
    -F "confirmWarnings=true" \
    "$BASE_URL/api/v1/skills/global/publish"
}

ensure_pending_review() {
  local version_id="$1"
  docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -c "UPDATE skill_version SET status = 'PENDING_REVIEW' WHERE id = $version_id;" >/dev/null 2>&1 || true
}

get_task_id() {
  local version_id="$1"
  docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -t -c "SELECT id FROM review_task WHERE skill_version_id = $version_id ORDER BY id DESC LIMIT 1;" | tr -d ' \n\r'
}

echo ""
echo "=== 分支 1: Approve 审核通过分支测试 ==="
USER1_COOKIE="$(create_normal_user_cookie)"
SKILL_APPROVE="approve-flow-skill-$RANDOM"
ZIP_APPROVE="$TEMP_DIR/approve.zip"
create_zip "$ZIP_APPROVE" "$SKILL_APPROVE" "Advanced Quantum Computing and Qubit Entanglement Analysis $RANDOM" "ApprovedAuthor" "Quantum entanglement is a phenomenon in quantum mechanics where the quantum states of two or more objects have to be described with reference to each other."

# 1. 真实普通用户上传包 (autoPublish 为 false，进入 PENDING_REVIEW 流程)
PUB_APP_RES="$(publish_skill_with_cookie "$ZIP_APPROVE" "$USER1_COOKIE")"
VERSION_ID_APP="$(docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -t -c "SELECT sv.id FROM skill_version sv JOIN skill s ON sv.skill_id = s.id WHERE s.slug = '$SKILL_APPROVE' ORDER BY sv.id DESC LIMIT 1;" | tr -d ' \n\r')"

if [ -n "$VERSION_ID_APP" ]; then
  log_pass "普通用户成功上传 Skill [$SKILL_APPROVE], 获取 VersionId: $VERSION_ID_APP"
else
  log_fail "普通用户上传失败" "$PUB_APP_RES"
  exit 1
fi

# 2. 模拟扫描完成转为 PENDING_REVIEW 状态并提取 Task ID
ensure_pending_review "$VERSION_ID_APP"
TASK_ID_APP="$(get_task_id "$VERSION_ID_APP")"

# 确认在 Approve 之前，Skill 详情中 authors 未绑定
PRE_APPROVE_DETAIL="$(curl -s -b "$ADMIN_COOKIE" "$BASE_URL/api/v1/skills/global/$SKILL_APPROVE" || true)"
if echo "$PRE_APPROVE_DETAIL" | grep -q '"authors":\["ApprovedAuthor"\]'; then
  log_fail "在 Approve 之前生产 Skill 被提前绑定了 authors!" "$PRE_APPROVE_DETAIL"
else
  log_pass "Approve 之前，生产 Skill 作者维持隔离未绑定"
fi

# 3. Admin 审批通过
CSRF_ADMIN="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$ADMIN_COOKIE" | tail -n 1 || true)"
APPROVE_RES="$(curl -s -X POST "$BASE_URL/api/v1/reviews/$TASK_ID_APP/approve" \
  -b "$ADMIN_COOKIE" -c "$ADMIN_COOKIE" \
  -H "X-XSRF-TOKEN: $CSRF_ADMIN" \
  -H "Content-Type: application/json" \
  -d '{"comment":"Approved via E2E test"}')"

if echo "$APPROVE_RES" | grep -q '"status":"APPROVED"'; then
  log_pass "Admin 审批通过 (Approve) 成功"
else
  log_fail "Admin 审批通过失败" "$APPROVE_RES"
fi

# 4. 验证 Approve 之后，Skill 详情暴露了正确的 authors 与 PUBLISHED 状态
POST_APPROVE_DETAIL="$(curl -s -b "$ADMIN_COOKIE" "$BASE_URL/api/v1/skills/global/$SKILL_APPROVE")"
if echo "$POST_APPROVE_DETAIL" | grep -q '"authors":\["ApprovedAuthor"\]'; then
  log_pass "Approve 通过后，生产 Skill 成功绑定了 authors: [ApprovedAuthor]"
else
  log_fail "Approve 通过后，Skill authors 绑定失败" "$POST_APPROVE_DETAIL"
fi

echo ""
echo "=== 分支 2: Reject 审核拒绝分支测试 ==="
USER2_COOKIE="$(create_normal_user_cookie)"
SKILL_REJECT="reject-flow-skill-$RANDOM"
ZIP_REJECT="$TEMP_DIR/reject.zip"
create_zip "$ZIP_REJECT" "$SKILL_REJECT" "Traditional Sichuan Culinary Gourmet Recipes Guide $RANDOM" "RejectedAuthor" "Sichuan cuisine is a style of Chinese cuisine originating from Sichuan Province."

# 1. 普通用户上传包
PUB_REJ_RES="$(publish_skill_with_cookie "$ZIP_REJECT" "$USER2_COOKIE")"
VERSION_ID_REJ="$(docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -t -c "SELECT sv.id FROM skill_version sv JOIN skill s ON sv.skill_id = s.id WHERE s.slug = '$SKILL_REJECT' ORDER BY sv.id DESC LIMIT 1;" | tr -d ' \n\r')"

ensure_pending_review "$VERSION_ID_REJ"
TASK_ID_REJ="$(get_task_id "$VERSION_ID_REJ")"

# 2. Admin 审批驳回
CSRF_ADMIN="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$ADMIN_COOKIE" | tail -n 1 || true)"
REJECT_RES="$(curl -s -X POST "$BASE_URL/api/v1/reviews/$TASK_ID_REJ/reject" \
  -b "$ADMIN_COOKIE" -c "$ADMIN_COOKIE" \
  -H "X-XSRF-TOKEN: $CSRF_ADMIN" \
  -H "Content-Type: application/json" \
  -d '{"comment":"Inappropriate content rejected"}')"

if echo "$REJECT_RES" | grep -q '"status":"REJECTED"'; then
  log_pass "Admin 审批驳回 (Reject) 成功"
else
  log_fail "Admin 审批驳回失败" "$REJECT_RES"
fi

# 3. 验证 Reject 之后，生产 Skill authors 未被污染
POST_REJECT_DETAIL="$(curl -s -b "$ADMIN_COOKIE" "$BASE_URL/api/v1/skills/global/$SKILL_REJECT" || true)"
if echo "$POST_REJECT_DETAIL" | grep -q '"authors":\["RejectedAuthor"\]'; then
  log_fail "Reject 拒绝之后生产 Skill 错误地绑定了 RejectedAuthor!" "$POST_REJECT_DETAIL"
else
  log_pass "Reject 拒绝之后生产 Skill 作者保持隔离，未受到污染"
fi

echo ""
echo "=== 分支 3: Withdraw 撤回分支测试 ==="
USER3_COOKIE="$(create_normal_user_cookie)"
SKILL_WITHDRAW="withdraw-flow-skill-$RANDOM"
ZIP_WITHDRAW="$TEMP_DIR/withdraw.zip"
create_zip "$ZIP_WITHDRAW" "$SKILL_WITHDRAW" "Automobile Internal Combustion Engine Maintenance Manual $RANDOM" "WithdrawAuthor" "An internal combustion engine is a heat engine in which the combustion of a fuel occurs."

PUB_WITH_RES="$(publish_skill_with_cookie "$ZIP_WITHDRAW" "$USER3_COOKIE")"
VERSION_ID_WITH="$(docker exec -i skillhub-postgres-1 psql -U skillhub -d skillhub -t -c "SELECT sv.id FROM skill_version sv JOIN skill s ON sv.skill_id = s.id WHERE s.slug = '$SKILL_WITHDRAW' ORDER BY sv.id DESC LIMIT 1;" | tr -d ' \n\r')"

ensure_pending_review "$VERSION_ID_WITH"
TASK_ID_WITH="$(get_task_id "$VERSION_ID_WITH")"

# 提交审核的用户本人调用 withdraw
CSRF_U3="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$USER3_COOKIE" | tail -n 1 || true)"
WITHDRAW_RES="$(curl -s -X POST "$BASE_URL/api/v1/reviews/$TASK_ID_WITH/withdraw" \
  -b "$USER3_COOKIE" -c "$USER3_COOKIE" \
  -H "X-XSRF-TOKEN: $CSRF_U3" \
  -H "Content-Type: application/json")"

if echo "$WITHDRAW_RES" | grep -q '"code":0'; then
  log_pass "提交用户本人成功撤回 (Withdraw) 审核请求"
else
  log_fail "撤回审核请求失败" "$WITHDRAW_RES"
fi

POST_WITHDRAW_DETAIL="$(curl -s -b "$ADMIN_COOKIE" "$BASE_URL/api/v1/skills/global/$SKILL_WITHDRAW" || true)"
if echo "$POST_WITHDRAW_DETAIL" | grep -q '"authors":\["WithdrawAuthor"\]'; then
  log_fail "Withdraw 撤回后生产 Skill 错误地绑定了 WithdrawAuthor!" "$POST_WITHDRAW_DETAIL"
else
  log_pass "Withdraw 撤回后生产 Skill 作者保持隔离未绑定"
fi

rm -f "$USER1_COOKIE" "$USER2_COOKIE" "$USER3_COOKIE"

echo ""
echo "=========================================="
echo "审批全流程分支测试结果: $PASS 项通过, $FAIL 项失败"
echo "=========================================="

if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
