# SkillHub Webhook 开发文档

> **版本**: 1.0 · **协议**: HTTP/1.1 · **数据格式**: JSON

---

## 目录

1. [概述](#概述)
2. [Webhook 作用域](#webhook-作用域)
3. [管理 API](#管理-api)
4. [事件类型一览](#事件类型一览)
5. [请求格式（SkillHub → 你的服务）](#请求格式)
6. [响应要求（你的服务 → SkillHub）](#响应要求)
7. [签名验证](#签名验证)
8. [重试机制](#重试机制)
9. [投递日志](#投递日志)
10. [各事件 Payload 详解](#各事件-payload-详解)
11. [Client 开发指南](#client-开发指南)
12. [代码示例](#代码示例)

---

## 概述

SkillHub Webhook 允许你订阅平台上发生的事件，并在事件触发时实时收到 HTTP 通知。

**工作流程：**

```
SkillHub 内部事件
      ↓
  事件监听器匹配订阅端点
      ↓
  写入 Redis 队列
      ↓
  队列消费者异步拉取
      ↓
  HTTP POST → 你的 Endpoint URL
      ↓
  2xx → 成功 / 非 2xx → 按退避策略重试
```

---

## Webhook 作用域

| 作用域 | 值 | 说明 |
|--------|-----|------|
| 全局 | `GLOBAL` | 接收平台所有命名空间的事件，仅 `SUPER_ADMIN` 可管理 |
| 命名空间 | `NAMESPACE` | 仅接收该命名空间下的事件，需 `SUPER_ADMIN` 管理 |

> **注意**：目前命名空间级别的 Webhook 管理接口也要求调用方具备 `SUPER_ADMIN` 角色。

---

## 管理 API

### 全局 Webhook（`SUPER_ADMIN` 专属）

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/v1/admin/webhooks` | 创建全局端点 |
| `GET` | `/api/v1/admin/webhooks` | 列出全局端点 |
| `GET` | `/api/v1/admin/webhooks/{id}` | 获取单个端点 |
| `PUT` | `/api/v1/admin/webhooks/{id}` | 更新端点 |
| `DELETE` | `/api/v1/admin/webhooks/{id}` | 删除端点 |
| `GET` | `/api/v1/admin/webhooks/{id}/logs` | 查看投递日志（分页） |
| `POST` | `/api/v1/admin/webhooks/{id}/test` | 发送测试事件 |

### 命名空间 Webhook

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/v1/namespaces/{slug}/webhooks` | 创建端点 |
| `GET` | `/api/v1/namespaces/{slug}/webhooks` | 列出端点 |
| `GET` | `/api/v1/namespaces/{slug}/webhooks/{id}` | 获取单个端点 |
| `PUT` | `/api/v1/namespaces/{slug}/webhooks/{id}` | 更新端点 |
| `DELETE` | `/api/v1/namespaces/{slug}/webhooks/{id}` | 删除端点 |
| `GET` | `/api/v1/namespaces/{slug}/webhooks/{id}/logs` | 查看投递日志（分页） |
| `POST` | `/api/v1/namespaces/{slug}/webhooks/{id}/test` | 发送测试事件 |

### 创建 / 更新端点请求体

```json
{
  "name": "我的 CI 通知",
  "url": "https://your-server.example.com/hooks/skillhub",
  "events": "skill.published,review.approved",
  "active": true
}
```

| 字段 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `name` | string | ✅ | 端点名称，最长 64 字符 |
| `url` | string | ✅ | 接收地址，必须 `http://` 或 `https://` 开头，最长 1024 字符 |
| `events` | string | ✅ | 逗号分隔的事件类型，使用 `*` 订阅全部事件 |
| `active` | boolean | ✅ | 是否启用（禁用后不会触发投递） |

### 端点响应结构

```json
{
  "code": 0,
  "message": "success",
  "data": {
    "id": 12,
    "name": "我的 CI 通知",
    "url": "https://your-server.example.com/hooks/skillhub",
    "active": true,
    "events": "skill.published,review.approved",
    "scope": "GLOBAL",
    "namespaceId": null,
    "creatorId": "user-abc",
    "createdAt": "2026-07-13T06:00:00Z",
    "updatedAt": "2026-07-13T06:00:00Z"
  }
}
```

---

## 事件类型一览

| 事件类型 | 触发时机 | 作用域 |
|----------|----------|--------|
| `skill.published` | Skill 版本发布（审核通过或管理员直发） | 命名空间 |
| `skill.yanked` | Skill 版本被下架 | 命名空间 |
| `skill.status_changed` | Skill 容器状态变更（ACTIVE/HIDDEN/ARCHIVED） | 命名空间 |
| `review.submitted` | 用户提交审核申请 | 命名空间 |
| `review.approved` | 管理员审核通过 | 命名空间 |
| `review.rejected` | 管理员审核拒绝 | 命名空间 |
| `promotion.submitted` | 提交 Skill 晋级申请 | 命名空间 |
| `promotion.approved` | 晋级申请通过 | 命名空间 |
| `promotion.rejected` | 晋级申请被拒绝 | 命名空间 |
| `report.submitted` | 用户举报 Skill | 命名空间 |
| `report.resolved` | 管理员处理举报 | 命名空间 |
| `test.ping` | 手动触发的测试事件 | 任意 |

> **提示**：使用 `"events": "*"` 可订阅所有事件类型，包括未来新增的事件。

---

## 请求格式

SkillHub 向你的 Endpoint URL 发出 `POST` 请求。

### 请求头

| Header | 示例值 | 说明 |
|--------|--------|------|
| `Content-Type` | `application/json` | 固定值 |
| `User-Agent` | `SkillHub-Webhook/1.0` | 固定值，可用于防火墙白名单 |
| `X-SkillHub-Event` | `skill.published` | 本次投递的事件类型 |
| `X-SkillHub-Delivery` | `550e8400-e29b-...` | 本次投递的唯一 ID（每次重试不同） |
| `X-SkillHub-Timestamp` | `1752393600` | 发送时刻的 Unix 秒级时间戳 |

### 请求体（Envelope 格式）

所有事件共享相同的外层 Envelope 结构：

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "event": "skill.published",
  "timestamp": "2026-07-13T06:00:00.000Z",
  "delivery_id": "d3b07384-...",
  "source": {
    "platform": "skillhub",
    "version": "1.0"
  },
  "actor": {
    "id": "user-abc123",
    "type": "user"
  },
  "data": {
    "..."
  }
}
```

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | string (UUID) | 事件的全局唯一 ID，同一事件重试时保持不变 |
| `event` | string | 事件类型，与 `X-SkillHub-Event` 请求头一致 |
| `timestamp` | string (ISO 8601) | 事件产生的时间（UTC） |
| `delivery_id` | string (UUID) | 本次投递 ID，每次重试会变化，与 `X-SkillHub-Delivery` 请求头一致 |
| `source.platform` | string | 固定为 `"skillhub"` |
| `source.version` | string | 固定为 `"1.0"` |
| `actor.id` | string | 触发此事件的操作者 ID；系统行为时为 `"system"` |
| `actor.type` | string | `"user"` 或 `"system"` |
| `data` | object | 事件专属数据，见下方各事件详解 |

---

## 响应要求

| 条件 | 含义 |
|------|------|
| HTTP 状态码 `2xx`（200–299） | ✅ 投递成功，停止重试 |
| HTTP 状态码非 `2xx` | ❌ 投递失败，触发重试 |
| 连接超时（5s）或请求超时（10s） | ❌ 投递失败，触发重试 |

**重要**：
- 你的 Endpoint **必须在 10 秒内**响应，否则视为超时失败。
- 响应体内容不影响投递结果判断（仅状态码有效），但会被记录在投递日志中（最多 2000 字符）。
- 建议 Endpoint 在收到请求后立即返回 `200 OK`，再异步处理业务逻辑，避免超时。

---

## 签名验证

> **警告**：当前实现**尚未对请求体做 HMAC 签名**。`X-SkillHub-Timestamp` 用于防重放参考，建议你的服务自行验证时间差（拒绝 >5 分钟的请求）。

**时间戳防重放示例（Python）：**

```python
import time

def is_valid_timestamp(ts_header: str, tolerance_seconds: int = 300) -> bool:
    try:
        ts = int(ts_header)
        return abs(time.time() - ts) <= tolerance_seconds
    except (ValueError, TypeError):
        return False
```

---

## 重试机制

当投递失败时，SkillHub 按以下策略自动重试：

| 次数 | 触发时机 | 延迟 |
|------|----------|------|
| 第 1 次（原始投递） | 立即 | — |
| 第 2 次（立即重试） | 第 1 次失败后立即执行 | 0s |
| 第 3 次 | 延迟队列调度 | 30s |
| 第 4 次 | 延迟队列调度 | 5min |
| 第 5 次 | 延迟队列调度 | 30min |
| 第 6 次（最后一次） | 延迟队列调度 | 2h |

> **注意**：若全部 6 次尝试均失败，系统将自动将该 Webhook 端点设为 **`active = false`（停用）**。需要在管理界面重新启用，并排查目标服务问题。

**幂等性要求**：由于重试机制的存在，同一个事件（相同 `id`）可能被投递多次（每次有不同的 `delivery_id`）。你的 Endpoint 应以 `id` 为唯一键实现幂等处理。

---

## 投递日志

通过日志 API 可查询历史投递记录：

```
GET /api/v1/admin/webhooks/{id}/logs?page=0&size=20
```

**日志条目结构：**

```json
{
  "id": 1001,
  "endpointId": 12,
  "eventId": "550e8400-...",
  "deliveryId": "d3b07384-...",
  "eventType": "skill.published",
  "payload": "{ ... }",
  "requestHeaders": "POST https://...\nContent-Type: application/json\n...",
  "responseStatus": 200,
  "responseBody": "ok",
  "durationMs": 143,
  "deliveredAt": "2026-07-13T06:00:01Z",
  "success": true
}
```

**日志保留策略：**

| 状态 | 保留时间 |
|------|----------|
| 投递成功（`success=true`） | 7 天 |
| 投递失败（`success=false`） | 30 天 |

---

## 各事件 Payload 详解

以下为各事件 `data` 字段的内容。所有事件的 `data` 中均包含 Skill 基础信息。

### Skill 基础字段（所有事件通用）

```json
"data": {
  "skillId": 42,
  "skillName": "My Awesome Skill",
  "slug": "my-awesome-skill",
  "namespace": "my-team"
}
```

---

### `skill.published` — Skill 版本发布

```json
{
  "id": "uuid",
  "event": "skill.published",
  "timestamp": "2026-07-13T06:00:00Z",
  "delivery_id": "uuid",
  "source": { "platform": "skillhub", "version": "1.0" },
  "actor": { "id": "user-abc", "type": "user" },
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "versionId": 7,
    "publisherId": "user-abc"
  }
}
```

| `data` 字段 | 说明 |
|-------------|------|
| `versionId` | 发布的版本 ID |
| `publisherId` | 发布人 ID |

---

### `skill.yanked` — Skill 版本下架

```json
{
  "event": "skill.yanked",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "versionId": 7,
    "actorUserId": "admin-xyz"
  }
}
```

| `data` 字段 | 说明 |
|-------------|------|
| `versionId` | 被下架的版本 ID |
| `actorUserId` | 执行下架操作的用户 ID |

---

### `skill.status_changed` — Skill 容器状态变更

```json
{
  "event": "skill.status_changed",
  "actor": { "id": "system", "type": "system" },
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "oldStatus": "ACTIVE",
    "newStatus": "ARCHIVED"
  }
}
```

| `data` 字段 | 可选值 |
|-------------|--------|
| `oldStatus` | `ACTIVE` / `HIDDEN` / `ARCHIVED` |
| `newStatus` | `ACTIVE` / `HIDDEN` / `ARCHIVED` |

---

### `review.submitted` — 提交审核

```json
{
  "event": "review.submitted",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "reviewId": 15,
    "versionId": 7,
    "submitterId": "user-abc"
  }
}
```

---

### `review.approved` — 审核通过

```json
{
  "event": "review.approved",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "reviewId": 15,
    "versionId": 7,
    "reviewerId": "admin-xyz",
    "submitterId": "user-abc"
  }
}
```

---

### `review.rejected` — 审核拒绝

```json
{
  "event": "review.rejected",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "reviewId": 15,
    "versionId": 7,
    "reviewerId": "admin-xyz",
    "submitterId": "user-abc",
    "reason": "代码质量不达标，请修改后重新提交"
  }
}
```

| `data` 字段 | 说明 |
|-------------|------|
| `reason` | 拒绝原因（可能为空） |

---

### `promotion.submitted` — 提交晋级申请

```json
{
  "event": "promotion.submitted",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "promotionId": 3,
    "versionId": 7,
    "submitterId": "user-abc"
  }
}
```

---

### `promotion.approved` — 晋级通过

```json
{
  "event": "promotion.approved",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "promotionId": 3,
    "reviewerId": "admin-xyz",
    "submitterId": "user-abc"
  }
}
```

---

### `promotion.rejected` — 晋级拒绝

```json
{
  "event": "promotion.rejected",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "promotionId": 3,
    "reviewerId": "admin-xyz",
    "submitterId": "user-abc",
    "reason": "该 Skill 缺少必要文档"
  }
}
```

---

### `report.submitted` — 举报提交

```json
{
  "event": "report.submitted",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "reportId": 8,
    "reporterId": "user-def"
  }
}
```

---

### `report.resolved` — 举报处理完毕

```json
{
  "event": "report.resolved",
  "data": {
    "skillId": 42,
    "skillName": "My Skill",
    "slug": "my-skill",
    "namespace": "my-team",
    "reportId": 8,
    "handlerId": "admin-xyz",
    "action": "DISMISSED"
  }
}
```

| `data` 字段 | 说明 |
|-------------|------|
| `handlerId` | 处理人 ID |
| `action` | 处理结果（具体值取决于业务实现） |

---

### `test.ping` — 测试事件

```json
{
  "id": "uuid",
  "event": "test.ping",
  "timestamp": "2026-07-13T06:00:00Z",
  "delivery_id": "uuid",
  "source": { "platform": "skillhub", "version": "1.0" },
  "actor": { "id": "admin-xyz", "type": "user" },
  "data": {
    "message": "Hello from SkillHub Webhook Test!"
  }
}
```

---

## Client 开发指南

### 核心要点清单

- [ ] 接收 `POST` 请求，`Content-Type: application/json`
- [ ] 验证 `X-SkillHub-Timestamp` 防重放（建议 ±5 分钟容忍窗口）
- [ ] 以**事件 `id`**做幂等去重，而不是 `delivery_id`
- [ ] 先返回 `200 OK`，再异步处理业务逻辑
- [ ] 不要依赖 `delivery_id` 做业务逻辑，它仅用于日志追踪
- [ ] 支持所有事件类型，对未知事件类型返回 `200` 并忽略

### 幂等处理建议

```
收到事件
  → 从 id (eventId) 查询本地去重表
  → 若已处理 → 直接返回 200
  → 若未处理 → 处理业务逻辑
              → 写入去重表（标记已处理）
              → 返回 200
```

### 错误处理建议

| 你的服务状态 | 建议响应 | 说明 |
|-------------|----------|------|
| 处理成功 | `200 OK` | 正常确认 |
| 业务规则校验失败 | `200 OK` | 返回 200 停止重试，内部记录错误 |
| 下游服务暂不可用 | `503` | 返回非 2xx 让 SkillHub 重试 |
| 解析请求失败 | `400` | 返回非 2xx 让 SkillHub 重试 |

---

## 代码示例

### Python（Flask）

```python
from flask import Flask, request, jsonify
import time

app = Flask(__name__)
processed_events = set()  # 生产环境建议用 Redis

@app.route('/hooks/skillhub', methods=['POST'])
def handle_webhook():
    # 1. 验证时间戳防重放
    ts = request.headers.get('X-SkillHub-Timestamp', '')
    try:
        if abs(time.time() - int(ts)) > 300:
            return jsonify({"error": "timestamp too old"}), 400
    except (ValueError, TypeError):
        return jsonify({"error": "invalid timestamp"}), 400

    payload = request.get_json()
    if not payload:
        return jsonify({"error": "invalid json"}), 400

    event_id = payload.get('id')
    event_type = payload.get('event')

    # 2. 幂等去重
    if event_id in processed_events:
        return jsonify({"status": "already processed"}), 200
    processed_events.add(event_id)

    # 3. 路由到对应处理器
    handlers = {
        'skill.published':  handle_skill_published,
        'review.approved':  handle_review_approved,
        'test.ping':        handle_test_ping,
    }

    handler = handlers.get(event_type)
    if handler:
        handler(payload)
    # 未知事件类型 → 静默忽略，仍返回 200

    return jsonify({"status": "ok"}), 200


def handle_skill_published(payload):
    data = payload['data']
    print(f"[skill.published] {data['namespace']}/{data['slug']} "
          f"version={data['versionId']} by {data['publisherId']}")

def handle_review_approved(payload):
    data = payload['data']
    print(f"[review.approved] reviewId={data['reviewId']} "
          f"skill={data['slug']} reviewer={data['reviewerId']}")

def handle_test_ping(payload):
    print(f"[test.ping] {payload['data']['message']}")
```

---

### Node.js（Express）

```javascript
const express = require('express');
const app = express();
app.use(express.json());

const processedEvents = new Set(); // 生产环境建议用 Redis

app.post('/hooks/skillhub', (req, res) => {
  // 1. 先返回 200，再异步处理
  res.status(200).json({ status: 'ok' });

  const ts = req.headers['x-skillhub-timestamp'];
  const now = Math.floor(Date.now() / 1000);
  if (Math.abs(now - parseInt(ts, 10)) > 300) {
    console.warn('Timestamp too old, ignoring event');
    return;
  }

  const { id: eventId, event, data, actor } = req.body;

  // 2. 幂等去重
  if (processedEvents.has(eventId)) {
    return;
  }
  processedEvents.add(eventId);

  // 3. 事件路由
  switch (event) {
    case 'skill.published':
      console.log(`[skill.published] ${data.namespace}/${data.slug} v${data.versionId}`);
      break;
    case 'review.approved':
      console.log(`[review.approved] reviewId=${data.reviewId}, skill=${data.slug}`);
      break;
    case 'skill.yanked':
      console.log(`[skill.yanked] ${data.slug} versionId=${data.versionId}`);
      break;
    case 'test.ping':
      console.log(`[test.ping] ${data.message}`);
      break;
    default:
      console.log(`[unknown event] ${event} — ignored`);
  }
});

app.listen(3000, () => console.log('Webhook receiver listening on :3000'));
```

---

### Java（Spring Boot）

```java
@RestController
public class SkillHubWebhookController {

    private final Set<String> processedEvents = ConcurrentHashMap.newKeySet();

    @PostMapping("/hooks/skillhub")
    public ResponseEntity<Map<String, String>> receive(
            @RequestHeader("X-SkillHub-Timestamp") String timestamp,
            @RequestHeader("X-SkillHub-Event") String eventType,
            @RequestBody Map<String, Object> payload) {

        // 1. 验证时间戳
        long ts = Long.parseLong(timestamp);
        if (Math.abs(Instant.now().getEpochSecond() - ts) > 300) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "timestamp too old"));
        }

        String eventId = (String) payload.get("id");

        // 2. 幂等去重（生产环境换 Redis setnx）
        if (!processedEvents.add(eventId)) {
            return ResponseEntity.ok(Map.of("status", "already processed"));
        }

        // 3. 先响应，异步处理
        CompletableFuture.runAsync(() -> handleEvent(eventType, payload));

        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    @SuppressWarnings("unchecked")
    private void handleEvent(String eventType, Map<String, Object> payload) {
        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        switch (eventType) {
            case "skill.published" ->
                log.info("[skill.published] slug={}, versionId={}",
                        data.get("slug"), data.get("versionId"));
            case "review.approved" ->
                log.info("[review.approved] reviewId={}, skill={}",
                        data.get("reviewId"), data.get("slug"));
            case "test.ping" ->
                log.info("[test.ping] {}", data.get("message"));
            default ->
                log.debug("Unknown event type: {}, ignored", eventType);
        }
    }
}
```
