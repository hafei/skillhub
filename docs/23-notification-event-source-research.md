# Skillhub 通知与 Webhook 事件源机制分析报告

本报告对 Skillhub 的**站内通知（IN_APP）系统**与**外部 Webhook 投递系统**的事件源、工作流以及所涉及的核心技术点进行全面梳理。

---

## 1. 整体架构与事件流拓扑

Skillhub 的通知机制遵循**事件驱动架构 (Event-Driven Architecture, EDA)**。业务层服务通过发布领域事件与具体的通知 and Webhook 投递逻辑解耦。

以下是事件处理的核心拓扑结构：

```mermaid
graph TD
    subgraph 领域服务层 (事件源)
        A1[SkillPublishService] -->|发布| E[领域事件 Domain Events]
        A2[ReviewService] -->|发布| E
        A3[PromotionService] -->|发布| E
        A4[SkillGovernanceService] -->|发布| E
        A5[UserProfileService] -->|发布| E
        A6[SkillReportService] -->|发布| E
    end

    subgraph 事务提交阶段
        E -->|TransactionPhase.AFTER_COMMIT| TA{事务是否成功?}
    end

    TA -->|是| Listener[Spring Event Listener]
    
    subgraph 站内信与 SSE 推送流程
        Listener -->|异步线程池| NEL[NotificationEventListener]
        NEL --> NPS[NotificationPreferenceService 偏好校验]
        NPS -->|已启用| NS[NotificationService 数据库持久化]
        NS --> SEM[SseEmitterManager 推送连接]
        SEM -->|SSE 长连接| Browser[前端浏览器 Client]
        Browser -->|监听到事件| RQ[React Query 缓存失效与局部刷新]
    end

    subgraph 外部 Webhook 投递流程
        Listener --> WEL[WebhookEventListener 端点路由]
        WEL -->|Redis Queue LPush| RQueue[(Redis List: 任务队列)]
        RQueue -->|BRPOP/阻塞式拉取| WQC[WebhookQueueConsumer 守护线程]
        WQC --> WS[WebhookService 网络投递]
        WS -->|投递失败且初次| Retry1[当前线程立即重试]
        Retry1 -->|仍失败| RZSet[(Redis ZSet: 延迟重试队列)]
        RZSet -->|5秒定时轮询过期| RQueue
    end
```

---

## 2. 核心事件源 (Event Sources) 梳理

所有的通知和 Webhook 发送，在底层的事件源全部来自于 `com.iflytek.skillhub.domain.event` 包下的领域事件（Domain Events）。以下是核心事件源及其发布点：

| 领域事件 | 触发源类与方法 | 触发场景说明 | 监听器与通知类型 |
| :--- | :--- | :--- | :--- |
| **SkillPublishedEvent** | [SkillPublishService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/skill/service/SkillPublishService.java)<br>`publishDirectly`<br>[PromotionService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/PromotionService.java)<br>`approvePromotion`<br>[ReviewService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/ReviewService.java)<br>`approveReview` | 技能版本成功发布。如果是管理员或审核通过触发，则技能直接转为已发布。 | 1. 发送给发布者本身，提示发布成功 (`SKILL_PUBLISHED`)。<br>2. 广播发送给该技能的所有订阅者 (`SUBSCRIPTION_NEW_VERSION`)。 |
| **SkillVersionYankedEvent** | [SkillGovernanceService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/skill/service/SkillGovernanceService.java)<br>`yankVersion` | 管理员强制下架技能的某个特定版本。 | 广播发送给所有订阅者，告知该版本被下架 (`SUBSCRIPTION_VERSION_YANKED`)。 |
| **ReviewSubmittedEvent** | [SkillPublishService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/skill/service/SkillPublishService.java)<br>`publishWithReview`<br>[ReviewService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/ReviewService.java)<br>`submitReview` | 普通用户上传技能版本时，自动触发审核申请提交。 | 获取 Namespace 下的所有 Admin 用户并发送审核提醒 (`REVIEW_SUBMITTED`)。 |
| **ProfileReviewSubmittedEvent** | [UserProfileService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/user/UserProfileService.java)<br>`updateProfile` | 当开启人工审核时，用户修改个人敏感信息会提交审核。 | 发送给平台用户管理员 (`PROFILE_REVIEW_SUBMITTED`)。 |
| **ReviewApprovedEvent** / **ReviewRejectedEvent** | [ReviewService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/ReviewService.java)<br>`approveReview` / `rejectReview` | 技能版本的提交审核请求被管理员审批通过或驳回。 | 发送给技能的提交者，告知审核结果 (`REVIEW_APPROVED` 或 `REVIEW_REJECTED`)。 |
| **PromotionSubmittedEvent** | [PromotionService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/PromotionService.java)<br>`submitPromotion` | 用户提交技能晋升到全局命名空间的申请。 | 发送给平台技能管理员 (`PROMOTION_SUBMITTED`) |
| **PromotionApprovedEvent** / **PromotionRejectedEvent** | [PromotionService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/PromotionService.java)<br>`approvePromotion` / `rejectPromotion` | 技能晋升全局空间的请求被管理员审批通过或驳回。 | 发送给晋升提交者，告知审批结果 (`PROMOTION_APPROVED` 或 `PROMOTION_REJECTED`)。 |
| **ReportSubmittedEvent** / **ReportResolvedEvent** | [SkillReportService.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/report/SkillReportService.java)<br>`reportSkill` / `resolveReport` | 技能遭到用户举报，以及该举报被管理员处理。 | 1. 提交时发送给平台技能管理员 (`REPORT_SUBMITTED`)。<br>2. 解决时发送给原始举报者，告知处理方案 (`REPORT_RESOLVED`)。 |

---

## 3. 站内通知与 SSE 实时投递流程

### 3.1 核心流程组件
1. **[NotificationEventListener.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/listener/NotificationEventListener.java)**：使用 `@TransactionalEventListener` 和 `@Async("skillhubEventExecutor")` 拦截领域事件并构建通知 DTO。
2. **[NotificationDispatcher.java](file:///Users/sean/repos/skillhub/server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationDispatcher.java)**：调度分发中心。首先校验用户偏好设置，决定是否要为用户屏蔽此类别的通知，然后再调用底层持久化和 SSE 推送。
3. **[NotificationService.java](file:///Users/sean/repos/skillhub/server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationService.java)**：负责将通知实体 `Notification` 写入 PostgreSQL 数据库，状态置为 `UNREAD`。
4. **[SseEmitterManager.java](file:///Users/sean/repos/skillhub/server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/sse/SseEmitterManager.java)**：维护服务端与客户端之间的 Server-Sent Events (SSE) 长连接，实现实时的消息推送。
5. **[NotificationController.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/controller/portal/NotificationController.java)**：提供 `/api/v1/notifications/sse` 长连接注册接口，以及已读标记、未读计数、历史列表拉取等 REST API。

### 3.2 关键技术实现点
* **事务级事件通知与背压异步化**：
  * `@TransactionalEventListener` 默认在事务提交后（`TransactionPhase.AFTER_COMMIT`）触发，防止业务报错回滚时，用户却收到了错误的实时通知。
  * 配合 `@Async("skillhubEventExecutor")`，事件处理在独立的后台线程池中异步运行。
  * 根据 [AsyncConfig.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/config/AsyncConfig.java)，线程池参数为：核心池 2 线程，最大池 4 线程，队列容量 100。拒绝策略采用 `CallerRunsPolicy`，当队列溢出时由调用方线程同步运行，起到天然的背压限制，保护系统内存不因为事件堆积而溢出。

* **连接管理与 Emitter 驱逐策略**：
  在 [SseEmitterManager.java](file:///Users/sean/repos/skillhub/server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/sse/SseEmitterManager.java) 中：
  * **全局连接限制**：配置 `MAX_TOTAL_EMITTERS = 1000`，超限直接拒绝新连接。
  * **单用户并发连接限制**：配置 `MAX_EMITTERS_PER_USER = 5`，当用户同时打开多个浏览器 Tab 页导致 Emitter 数量超标时，将最旧的连接（队列头部）执行 `emitter.complete()` 主动驱逐。
  * **单次清理原子化**：自定义 `TrackedEmitter` record，搭配 `AtomicBoolean cleaned` 控制连接的生命周期。在 `onCompletion`/`onTimeout`/`onError` 回调中采用 `compareAndSet` 原子操作，确保全局计数和集合清理在并发场景下只被处理一次。
  * **定时心跳保活**：基于 Spring Scheduler，每 30 秒执行一次 `heartbeat()`。通过向客户端发送注释包 `comment("ping")`，能够维持代理网关（如 Nginx、CDN）的 TCP 连接不因无流量超时而被切断，同时主动捕获 `IOException` 及时清理失效死链接。

### 3.3 客户端 SSE 交互设计
前端逻辑位于 [use-notification-sse.ts](file:///Users/sean/repos/skillhub/web/src/features/notification/use-notification-sse.ts) 与 [notification-sse-coordinator.ts](file:///Users/sean/repos/skillhub/web/src/features/notification/notification-sse-coordinator.ts)：
* **防抖/防请求循环优化**：
  在客户端建立 SSE 连接成功时，**不做**未读数量的拉取（只在页面首次加载时 Hydrate 一次）。通知的未读数增加纯由推送事件中的 `notification` 触发本地自增，防止因为连接短暂闪断和高频重连变成“近乎轮询”的灾难流量。
* **指数退避重连机制 (Exponential Backoff)**：
  当发生网络异常导致 SSE 断开时，客户端采用 `delay = Math.min(reconnectDelayMs * 2, MAX_RECONNECT_DELAY_MS)` 的退避算法计算重连间隔（从 1s 逐步翻倍递增到上限 30s），并在一旦重新连接成功后恢复为 1s。这有效避免了在服务器重启或网络发生抖动时，数十万客户端瞬间并发发起连接重建导致的“惊群效应（Thundering Herd）”。
* **React Query 缓存更新机制**：
  监听到通知后，通过 `queryClient.invalidateQueries` 使通知列表的 Cache 失效。React Query 会静默地重新获取列表，从而使用户在不需要手动刷新浏览器的情况下实时看到新消息通知。

---

## 4. 外部 Webhook 异步投递与重试体系

为了支持企业级自动化集成，Skillhub 对相同的领域事件还提供了平行的 **Webhook 投递** 链路。其架构相比站内通知更侧重于**高吞吐量缓冲、高可用容错、幂等传输与延时重试**。

### 4.1 核心投递流向
1. **事件过滤与信封打包**：
   [WebhookEventListener.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/listener/WebhookEventListener.java) 监听到事件后，从 `WebhookEndpointRepository` 查询订阅该事件的活跃端点（支持 Global 全局端点与 Namespace 级别的空间独立端点）。接着，打包为包含 `eventId`/`eventType`/`timestamp`/`operatorId`/`data` 的统一消息信封。
2. **Redis 异步缓冲队列**：
   调用 [WebhookService.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/service/WebhookService.java) 的 `deliverAsync` 方法，将任务进行 JSON 序列化并 `leftPush` 进 Redis 的普通的 List 队列中：`skillhub:webhook:queue`。
3. **单线程阻塞拉取**：
   [WebhookQueueConsumer.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/task/WebhookQueueConsumer.java) 作为后台守护消费任务。其在 `afterPropertiesSet` 时创建了单线程的 `ExecutorService`，持续在一个 while 循环中调用 Redis 的 `rightPop(QUEUE_KEY, 5, TimeUnit.SECONDS)`。在有数据时及时弹出并提交任务。
4. **请求构造与签名加密**：
   `WebhookService.deliverSync` 将信封序列化后重建为标准的 JSON Payload。构造 POST 请求投递，超时硬编码限制为 10 秒。
   * 自定义请求头包含：`X-SkillHub-Timestamp`，`X-SkillHub-Delivery`（单次投递唯一 ID），`X-SkillHub-Event`。

### 4.2 阶梯式的多级重试与端点熔断机制
当 Webhook 投递的 HTTP 响应状态码不属于 2xx 或发生连接异常时，系统会启动如下高级重试逻辑：

```
投递失败
  │
  ├──► [第 1 次尝试失败] ──► 立即在当前线程内发起一次同步重试 (应对偶发网络瞬时抖动)
  │
  ├──► [第 2 - 5 次重试] ──► 计算阶梯式指数退避延迟时间:
  │                          • 第 2 次: 延迟 30 秒
  │                          • 第 3 次: 延迟 5 分钟
  │                          • 第 4 次: 延迟 30 分钟
  │                          • 第 5 次: 延迟 2 小时
  │                          └──► 将任务加入 Redis ZSet 延迟队列 "skillhub:webhook:delayed_queue"
  │
  └──► [第 5 次重试后仍失败] ──► 端点熔断保护:
                             • 调用 endpoint.setActive(false) 强制冻结端点，不再进行后续事件推送
                             • 保护外部无效目标拖垮系统本地的消费队列
```

* **延迟重试调度机制**：
  `WebhookQueueConsumer.java` 内部配置了 Spring 定时任务 `@Scheduled(fixedDelay = 5000)`，每 5 秒轮询一次 Redis 延迟 ZSet 队列，拉取 Score（即允许运行的绝对时间戳）小于等于当前系统时间的所有任务。将它们从 ZSet 中移除后，重新 `leftPush` 送回普通任务队列 `skillhub:webhook:queue` 等待消费。

---

## 5. 数据生命周期与清理机制

为了防止数据库记录无限制膨胀，通知和 Webhook 系统均配置了精细的物理数据清理策略。

### 5.1 站内信定时清理 (Retention)
在 [NotificationCleanupTask.java](file:///Users/sean/repos/skillhub/server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationCleanupTask.java) 中，每天凌晨 2 点（`@Scheduled(cron = "0 0 2 * * *")`）触发清理：
* **已读通知保留** 30 ；`deleteByStatusAndCreatedAtBefore(NotificationStatus.READ, now - 30 days)`
* **未读通知保留** 90 ；`deleteByStatusAndCreatedAtBefore(NotificationStatus.UNREAD, now - 90 days)`

### 5.2 Webhook 投递日志定时清理
在 [WebhookService.java](file:///Users/sean/repos/skillhub/server/skillhub-app/src/main/java/com/iflytek/skillhub/service/WebhookService.java) 中，每天凌晨 2 点（`@Scheduled(cron = "0 0 2 * * ?")`）触发日志物理删除：
* **成功发送的日志**仅保留 7 天。
* **失败发送的日志**保留 30 天，用于提供给管理员/开发者更长的故障诊断排查周期。

---

## 6. 技术栈与设计亮点总结

1. **事务后置提交 (After-Commit Execution)**：使用 Spring `@TransactionalEventListener`，天然规避了写操作回滚带来的“假通知”数据不一致问题。
2. **轻量级 Redis 异步队列方案**：避免引入复杂笨重的消息中间件（如 RabbitMQ/Kafka），使用 Redis List + 守护线程 BRPOP 实现标准队列，配合 Redis ZSet + Spring 定时任务调度器实现分布式延迟重试队列，简单且极其高效。
3. **退避避雷与重试熔断**：
   * 客户端 SSE 建立时防重连请求风暴。
   * 客户端重连采用指数退避防惊群。
   * Webhook 重试失败次数超限后自动将 Endpoint 设为 inactive，防止不断请求错误链接产生的系统资源倾斜。
4. **背压防内存溢出保护**：Spring `@Async` 后台线程池结合 `CallerRunsPolicy` 拒绝策略，在队列满载时通过将异步转换为同步，强制阻塞业务发起端，提供系统级的过载自我防护能力。
