# SkillHub Webhook 通知机制设计

> **范围**：仅设计，不涉及代码实现。本文档忽略现有 webhook 代码，从 Skill 生命周期出发重新梳理事件模型和通知机制。

---

## 1. Skill 生命周期事件全景

### 1.1 状态模型回顾

```
【Skill 容器状态】               【SkillVersion 版本状态】
  ACTIVE  ──archive──►  ARCHIVED    PENDING_REVIEW ──approve──► PUBLISHED ──yank──► YANKED
     ▲                                    │                          │
     └──unarchive──────────────────────   └──reject──► REJECTED      └──(重算 latest)
                                          └──withdraw──► DRAFT
                                                          │
                                                          └──upload──► PENDING_REVIEW

【可见性覆盖层（独立于状态机）】
  hidden = true / false  （不参与版本状态，仅治理标记）
```

### 1.2 事件分类矩阵

按触发动作和责任方对事件进行分类：

**🔵 版本生命周期事件**

| 类别 | 事件名称（建议） | 触发时机 | 责任方 |
|------|----------------|---------|--------|
| **版本发布** | `skill.version.published` | 版本状态变为 `PUBLISHED`（三条路径，见下文） | 审核通过 / SUPER_ADMIN 直发 / 晋级通过 |
| **版本待审** | `skill.version.pending_review` | 版本进入 `PENDING_REVIEW`（手动提交或发布自动触发） | 提交人 / 系统 |
| **审核拒绝** | `skill.version.rejected` | 审核人拒绝，版本状态变为 `REJECTED` | 审核人 |
| **版本被 Yank** | `skill.version.yanked` | 已发布版本被撤回，`PUBLISHED → YANKED` | 平台治理（SKILL_ADMIN/SUPER_ADMIN） |
| **撤回提审** | `skill.version.review_withdrawn` | 提交人撤回待审版本，`PENDING_REVIEW → DRAFT` | 提交人 |
| **版本删除** | `skill.version.deleted` | 单个 `DRAFT/REJECTED/SCAN_FAILED/UPLOADED` 版本被删除 | namespace OWNER/ADMIN |
| **扫描开始** | `skill.version.scan_started` | 版本进入 `SCANNING` 状态 | 系统 |
| **扫描失败** | `skill.version.scan_failed` | 扫描完成，版本进入 `SCAN_FAILED` | 系统 |
| **下载** | `skill.version.downloaded` | 某版本被下载（高频，默认不含于 `*`） | 匿名/用户 |

**🟡 技能容器与治理事件**

| 类别 | 事件名称（建议） | 触发时机 | 责任方 |
|------|----------------|---------|--------|
| **归档** | `skill.archived` | Skill 容器状态变为 `ARCHIVED` | namespace OWNER/ADMIN |
| **恢复归档** | `skill.unarchived` | Skill 容器状态变为 `ACTIVE` | namespace OWNER/ADMIN |
| **隐藏** | `skill.hidden` | `hidden = true` 治理覆盖层触发（独立于状态机） | SUPER_ADMIN |
| **恢复可见** | `skill.unhidden` | `hidden = false` 治理覆盖层触发 | SUPER_ADMIN |
| **技能删除** | `skill.deleted` | Skill 被彻底删除（管理员强删或所有版本删尽） | namespace OWNER/ADMIN 或 SUPER_ADMIN |

**🟢 审核与晋级事件**

| 类别 | 事件名称（建议） | 触发时机 | 责任方 |
|------|----------------|---------|--------|
| **提交审核** | `review.submitted` | 创建 ReviewTask | 提交人 / 系统 |
| **审核通过** | `review.approved` | ReviewTask 被标记为 APPROVED，同时触发 `skill.version.published` | 审核人 |
| **审核拒绝** | `review.rejected` | ReviewTask 被标记为 REJECTED | 审核人 |
| **晋级提交** | `promotion.submitted` | 提交晋级到全局命名空间申请 | namespace 成员 |
| **晋级通过** | `promotion.approved` | 晋级申请通过，同时在全局命名空间创建 skill 并触发 `skill.version.published` | SKILL_ADMIN/SUPER_ADMIN |
| **晋级拒绝** | `promotion.rejected` | 晋级申请被拒绝 | SKILL_ADMIN/SUPER_ADMIN |

**🔴 举报事件**

| 类别 | 事件名称（建议） | 触发时机 | 责任方 |
|------|----------------|---------|--------|
| **提交举报** | `skill.report.submitted` | 用户提交举报 | 举报用户 |
| **举报处理** | `skill.report.resolved` | 管理员处理举报（接受或驳回均触发） | SUPER_ADMIN/SKILL_ADMIN |

**🔵 社交事件（可选，高频）**

| 类别 | 事件名称（建议） | 触发时机 | 备注 |
|------|----------------|---------|------|
| **收藏** | `skill.starred` | 用户收藏 skill | 默认不含于 `*` |
| **取消收藏** | `skill.unstarred` | 用户取消收藏 | 默认不含于 `*` |
| **评分** | `skill.rated` | 用户评分 | 默认不含于 `*` |
| **订阅** | `skill.subscribed` | 用户订阅更新通知 | 默认不含于 `*` |
| **取消订阅** | `skill.unsubscribed` | 用户取消订阅 | 默认不含于 `*` |

> **注意**：
> - `skill.version.downloaded` 属于高频事件，建议通过独立配置开关控制，避免 webhook 被淹没。
> - 社交事件（星标、评分、订阅）同样是高频事件，默认不包含在通配符 `*` 中。
> - `skill.version.published` 有**三条触发路径**：① SUPER_ADMIN 直发；② 普通审核通过（同时发 `review.approved`）；③ 晋级审核通过（同时发 `promotion.approved`）。
> - `skill.hidden` / `skill.unhidden` 属于独立治理叠加层，**不经过** SkillStatusChangedEvent，需单独捕获 hide/unhide 服务操作来触发。

---

## 2. 事件 Payload 设计

### 2.1 统一信封结构（Envelope）

所有 webhook 事件使用相同的外层信封，内层 `data` 因事件类型不同而变化：

```json
{
  "id": "wh-evt-01JZ3KXYZ",          // 全局唯一事件 ID（UUID v7 或 ULID），用于幂等去重
  "event": "skill.version.published", // 事件类型名称
  "action": "published",              // 子动作（可选，辅助区分）
  "timestamp": "2026-07-10T06:00:00Z",// 事件发生时间（UTC ISO-8601）
  "delivery_id": "dlv-abc123",        // 本次投递唯一 ID（与 endpoint 绑定）
  "source": {
    "platform": "skillhub",
    "version": "1.0"
  },
  "actor": {
    "id": "user-123",                 // 触发动作的用户 ID（系统触发则为 null）
    "type": "user"                    // "user" | "system" | "admin"
  },
  "data": { /* 事件具体内容，见下方各事件定义 */ }
}
```

### 2.2 各事件 `data` 字段定义

#### `skill.version.published`
```json
{
  "skill": {
    "id": "42",
    "namespace": "my-team",
    "slug": "my-skill",
    "visibility": "PUBLIC"
  },
  "version": {
    "id": "v-789",
    "version": "1.2.0",
    "status": "PUBLISHED",
    "publishedAt": "2026-07-10T06:00:00Z",
    "latestVersionId": "v-789",    // 发布后的 latest 指针（可能与 id 一致）
    "isLatest": true,              // 该版本是否成为 latest
    "fileCount": 12,
    "totalBytes": 204800
  },
  "reviewTask": {                  // SUPER_ADMIN 直发时为 null
    "id": "rt-456",
    "reviewedBy": "admin-user-id",
    "reviewedAt": "2026-07-10T05:59:00Z"
  }
}
```

#### `skill.version.pending_review`
```json
{
  "skill": {
    "id": "42",
    "namespace": "my-team",
    "slug": "my-skill",
    "visibility": "PUBLIC"
  },
  "version": {
    "id": "v-789",
    "version": "1.2.0",
    "status": "PENDING_REVIEW",
    "submittedAt": "2026-07-10T06:00:00Z"
  },
  "reviewTask": {
    "id": "rt-456",
    "status": "PENDING"
  }
}
```

#### `skill.version.rejected`
```json
{
  "skill": { "id": "42", "namespace": "my-team", "slug": "my-skill" },
  "version": {
    "id": "v-789",
    "version": "1.2.0",
    "status": "REJECTED",
    "rejectedAt": "2026-07-10T06:00:00Z"
  },
  "reviewTask": {
    "id": "rt-456",
    "status": "REJECTED",
    "reason": "Package contains disallowed file types.",
    "reviewedBy": "admin-user-id"
  }
}
```

#### `skill.version.yanked`
```json
{
  "skill": { "id": "42", "namespace": "my-team", "slug": "my-skill" },
  "version": {
    "id": "v-789",
    "version": "1.2.0",
    "status": "YANKED",
    "yankedAt": "2026-07-10T06:00:00Z"
  },
  "latestVersionRecalculated": true,
  "newLatestVersionId": "v-700"    // null 如果无剩余已发布版本
}
```

#### `skill.archived` / `skill.unarchived`
```json
{
  "skill": {
    "id": "42",
    "namespace": "my-team",
    "slug": "my-skill",
    "status": "ARCHIVED",          // 或 "ACTIVE"
    "changedAt": "2026-07-10T06:00:00Z"
  }
}
```

#### `skill.hidden` / `skill.unhidden`
```json
{
  "skill": {
    "id": "42",
    "namespace": "my-team",
    "slug": "my-skill",
    "hidden": true,                // 或 false
    "changedAt": "2026-07-10T06:00:00Z"
  }
}
```

#### `skill.version.scan_failed`
```json
{
  "skill": { "id": "42", "namespace": "my-team", "slug": "my-skill" },
  "version": {
    "id": "v-789",
    "version": "1.2.0",
    "status": "SCAN_FAILED"
  },
  "scan": {
    "scanId": "scan-001",
    "failedAt": "2026-07-10T06:00:00Z",
    "summary": "Malware signature detected in script.sh"
  }
}
```

---

## 3. Webhook 注册模型设计

### 3.1 Scope 划分

| Scope | 管理者 | 覆盖范围 | 可订阅事件 |
|-------|--------|---------|-----------|
| `GLOBAL` | SUPER_ADMIN | 平台所有命名空间 | 所有事件 |
| `NAMESPACE` | namespace OWNER/ADMIN | 仅该命名空间下的 skill 事件 | 排除平台治理类事件（如 `skill.hidden`）|

> **设计意图**：命名空间级 webhook 不接收平台治理事件（`skill.hidden`、`skill.unhidden`），这类事件只路由到 GLOBAL webhook，以保持权限边界清晰。

### 3.2 事件订阅策略

- **通配符**：`events = ["*"]` 订阅该 Scope 下所有事件
- **精确订阅**：`events = ["skill.version.published", "skill.version.yanked"]`
- **类别通配**（推荐设计扩展）：`events = ["skill.version.*"]` 订阅所有版本事件
- **排除高频事件**：`skill.version.downloaded` 默认**不**包含在通配符 `*` 内，需显式订阅

### 3.3 Endpoint 模型（概念）

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | string | Endpoint 唯一 ID |
| `url` | string | HTTPS 目标地址（必须 HTTPS） |
| `secret` | string | HMAC-SHA256 签名密钥（只在创建时返回明文，之后不再暴露） |
| `active` | boolean | 是否启用 |
| `events` | string[] | 订阅的事件类型列表，或 `["*"]` |
| `scope` | enum | `GLOBAL` \| `NAMESPACE` |
| `namespaceId` | string? | Scope 为 NAMESPACE 时必填 |
| `description` | string? | 可选的描述信息 |
| `createdAt` | Instant | 创建时间 |
| `updatedAt` | Instant | 最后更新时间 |

---

## 4. 投递机制设计

### 4.1 整体架构

```
领域事件（Spring @ApplicationEvent）
     │
     ▼
WebhookEventDispatcher                  ← 事件转换 + 路由
     │
     ├──(同步)──► 入队 WebhookDeliveryTask  ← Spring @Async 或消息队列（Redis List / MQ）
     │
     ▼
WebhookDeliveryWorker                   ← 实际 HTTP 投递
     │
     ├── 成功 (2xx) → 记录 DeliveryLog (success=true)
     └── 失败 → 进入重试队列
              ↓
         指数退避重试（最多 N 次）
              ↓
         超出重试上限 → 标记 endpoint 为可疑，通知管理员
```

### 4.2 HTTP 请求规范

**请求方法**：`POST`

**请求头**：

| Header | 格式 | 说明 |
|--------|------|------|
| `Content-Type` | `application/json` | |
| `X-SkillHub-Event` | `skill.version.published` | 事件类型 |
| `X-SkillHub-Delivery` | `dlv-abc123` | 本次投递 ID |
| `X-SkillHub-Signature-256` | `sha256=<hex>` | HMAC-SHA256(secret, body) |
| `X-SkillHub-Timestamp` | `1720598400` | Unix 时间戳，防重放 |
| `User-Agent` | `SkillHub-Webhook/1.0` | |

**签名算法**：
```
signature = HMAC-SHA256(key=secret, message=raw_body_bytes)
header = "sha256=" + hex(signature)
```
接收方验签时应拒绝超过 5 分钟的时间戳（防重放攻击）。

**超时**：单次 HTTP 请求超时设为 **10 秒**。

**成功判定**：响应状态码 `2xx` 视为成功；其余均视为失败。

### 4.3 重试策略

| 重试次数 | 等待时长 |
|---------|---------|
| 第 1 次 | 立即重试 |
| 第 2 次 | 30 秒后 |
| 第 3 次 | 5 分钟后 |
| 第 4 次 | 30 分钟后 |
| 第 5 次 | 2 小时后 |
| 超过 5 次 | 停止重试，标记为 `EXHAUSTED`，通知 endpoint 创建人 |

> **指数退避 + Jitter**：实际等待时间加入随机抖动（±20%），避免大量 endpoint 同时重试形成"惊群"。

### 4.4 自动熔断

连续失败超过阈值（如 24 小时内 > 30 次失败）时，自动将 endpoint 的 `active` 标记挂起（`SUSPENDED`），并向创建人发送通知。Endpoint 创建人可在控制台手动重新激活。

---

## 5. 事件路由规则

```
领域事件发生
     │
     ├── 查询所有 active=true 的 endpoint
     │
     ├── GLOBAL endpoint → 接收所有命名空间事件
     │
     └── NAMESPACE endpoint
              └── 仅接收 namespaceId 匹配的事件
                        └── 且排除 platform治理事件
                              （skill.hidden / skill.unhidden）
```

**路由细节**：
- `skill.version.downloaded` 默认不路由到通配符 `*` 订阅，需显式配置
- 匿名触发的下载事件 `actor.id = null`
- 同一事件对多个 endpoint 并发投递，互不影响

---

## 6. API 设计

### 6.1 Namespace 级 Webhook 管理

| 方法 | 路径 | 权限 | 说明 |
|------|------|------|------|
| `GET` | `/api/v1/namespaces/{slug}/webhooks` | namespace OWNER/ADMIN | 列出 Endpoint |
| `POST` | `/api/v1/namespaces/{slug}/webhooks` | namespace OWNER/ADMIN | 创建 Endpoint |
| `GET` | `/api/v1/namespaces/{slug}/webhooks/{id}` | namespace OWNER/ADMIN | 查询 Endpoint 详情 |
| `PUT` | `/api/v1/namespaces/{slug}/webhooks/{id}` | namespace OWNER/ADMIN | 更新 Endpoint |
| `DELETE` | `/api/v1/namespaces/{slug}/webhooks/{id}` | namespace OWNER/ADMIN | 删除 Endpoint |
| `POST` | `/api/v1/namespaces/{slug}/webhooks/{id}/ping` | namespace OWNER/ADMIN | 发送测试 Ping 事件 |
| `GET` | `/api/v1/namespaces/{slug}/webhooks/{id}/deliveries` | namespace OWNER/ADMIN | 投递日志列表 |
| `POST` | `/api/v1/namespaces/{slug}/webhooks/{id}/deliveries/{deliveryId}/redeliver` | namespace OWNER/ADMIN | 手动重新投递 |

### 6.2 Admin 级 Global Webhook 管理

| 方法 | 路径 | 权限 | 说明 |
|------|------|------|------|
| `GET` | `/api/v1/admin/webhooks` | SUPER_ADMIN | 列出全局 Endpoint |
| `POST` | `/api/v1/admin/webhooks` | SUPER_ADMIN | 创建全局 Endpoint |
| `PUT` | `/api/v1/admin/webhooks/{id}` | SUPER_ADMIN | 更新全局 Endpoint |
| `DELETE` | `/api/v1/admin/webhooks/{id}` | SUPER_ADMIN | 删除全局 Endpoint |
| `GET` | `/api/v1/admin/webhooks/{id}/deliveries` | SUPER_ADMIN | 投递日志 |
| `POST` | `/api/v1/admin/webhooks/{id}/ping` | SUPER_ADMIN | 发送测试 Ping |

### 6.3 Ping 事件 Payload

```json
{
  "id": "wh-evt-ping-xyz",
  "event": "ping",
  "timestamp": "2026-07-10T06:00:00Z",
  "delivery_id": "dlv-ping-abc",
  "source": { "platform": "skillhub", "version": "1.0" },
  "actor": { "id": "user-123", "type": "user" },
  "data": {
    "message": "Webhook endpoint verification ping",
    "endpointId": "wh-001"
  }
}
```

### 6.4 创建 Endpoint 请求/响应示例

**Request**
```json
{
  "url": "https://example.com/hooks/skillhub",
  "secret": "my-secret-key",
  "events": ["skill.version.published", "skill.version.yanked"],
  "active": true,
  "description": "CI/CD 触发钩子"
}
```

**Response（secret 仅首次创建时明文返回）**
```json
{
  "code": 0,
  "msg": "创建成功",
  "data": {
    "id": "wh-001",
    "url": "https://example.com/hooks/skillhub",
    "secret": "my-secret-key",
    "events": ["skill.version.published", "skill.version.yanked"],
    "active": true,
    "scope": "NAMESPACE",
    "namespaceId": "ns-42",
    "createdAt": "2026-07-10T06:00:00Z"
  }
}
```

---

## 7. 安全设计

### 7.1 Secret 存储

- Secret 在数据库中**不存储明文**，使用不可逆哈希（如 PBKDF2 或 bcrypt）或对称加密（AES-GCM，密钥存 KMS/环境变量）
- 如果用哈希，签名时需重新读取加密后的原始值，因此推荐**对称加密存储**（可解密用于签名）

### 7.2 URL 验证

创建 Endpoint 时校验：
- 协议必须为 `https://`（生产环境；开发环境可配置允许 `http://localhost`）
- 不允许内网 IP（SSRF 防护）：拒绝 `10.x.x.x`、`172.16-31.x.x` 等
- 不允许 Link-local 和 Loopback 地址

### 7.3 请求体大小限制

单次 webhook 投递 payload 上限：**512KB**。

### 7.4 数量限制

| 维度 | 默认上限 |
|------|---------|
| 每个 Namespace 的 NAMESPACE Endpoint 数量 | 10 个 |
| 全局 GLOBAL Endpoint 数量 | 50 个 |

---

## 8. 可观测性

### 8.1 投递日志保留策略

| 状态 | 保留时长 |
|------|---------|
| 成功 (success=true) | 7 天 |
| 失败 (success=false) | 30 天 |
| EXHAUSTED | 90 天 |

### 8.2 监控指标（Micrometer）

| 指标名 | 类型 | 说明 |
|--------|------|------|
| `webhook.deliveries.total` | Counter | 总投递次数，按 `event` / `status` 分组 |
| `webhook.deliveries.duration` | Timer | 单次投递耗时 |
| `webhook.retries.total` | Counter | 重试次数 |
| `webhook.endpoints.suspended` | Gauge | 当前被挂起的 Endpoint 数量 |

### 8.3 事件日志查询 API

投递日志列表支持过滤：
- `eventType`：事件类型
- `success`：成功/失败
- `startTime` / `endTime`：时间范围
- `page` / `size`：分页

---

## 9. 已有实现与本设计的差异对比

> 本节仅用于梳理差距，不作为实现评价。

| 维度 | 现有实现 | 本设计建议 |
|------|---------|-----------|
| 事件类型枚举 | 未见显式事件类型枚举 | 建立 `WebhookEventType` 枚举 |
| 事件覆盖 | 未知（实现未完整阅读） | 完整覆盖 14 类生命周期事件 |
| Payload 格式 | 未知 | 统一信封结构 + 事件特定 data |
| Secret 存储 | 明文存储于 `webhook_endpoint.secret` | 对称加密存储 |
| SSRF 防护 | 未见 | URL 注册时校验内网 IP |
| 高频事件处理 | 未知 | `downloaded` 独立开关、不含于 `*` |
| 类别通配符 | 仅 `*` 或精确列表 | 建议支持 `skill.version.*` 前缀通配 |
| 熔断机制 | 未知 | 连续失败后自动 SUSPEND |
| Ping 测试 | 未知 | 独立 `/ping` 接口 |

---

## 10. 设计决策备忘

1. **为什么 `skill.version.downloaded` 排除在 `*` 之外**  
   技能被高频下载时会产生大量事件，大多数 webhook 消费者（CI/CD、审计系统）对此不感兴趣。把它排除在默认订阅外，避免 webhook 被淹没。需要的消费者可显式订阅。

2. **为什么 `skill.hidden/unhidden` 只路由到 GLOBAL**  
   隐藏是平台治理行为，命名空间管理员无权看到这个信号，只有平台层消费者（如合规审计系统）需要它。

3. **为什么推荐对称加密存储 Secret Archetype**  
   HMAC-SHA256 签名需要使用 Secret 原文，哈希后不可逆，无法用于签名生成。因此 Secret 必须可恢复（对称加密）或维持明文（不安全），推荐用 AES-GCM + 外部 KMS 密钥。

4. **事件 ID 用 ULID 而不是 UUID v4**  
   ULID 天然有序，方便按时间排序查询，同时具备全局唯一性。

5. **为什么需要 `delivery_id` 与 `id`（event_id）两个字段**  
   同一事件可能因重试被多次投递到同一 endpoint；`id` 是事件本身的唯一 ID（幂等键），`delivery_id` 标识本次具体投递。接收方可用 `id` 去重，用 `delivery_id` 对应投递日志。
