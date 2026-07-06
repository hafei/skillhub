# SkillHub 认证与用户管理系统深度剖析

本篇文档旨在深度解密 SkillHub 基于 Spring Security 架构的认证、用户系统管理与权限控制体系。本文将结合 SkillHub 底层源码，重点剖析从 SSO 服务（或 OAuth2 / 本地认证）获取用户名之后，SkillHub 是如何在内存、数据库和会话层对其进行映射、转换、持久化以及权限校验的。

---

## 1. 核心概念科普：消除认知盲区

在深入源码之前，我们首先需要理清两个在 SkillHub 中频繁出现、容易让人产生混淆的自定义概念。**请注意，这两个概念都不是 Spring Security 框架内置的技术，而是 SkillHub 项目为了解耦认证源与规范会话建立而自行设计的业务机制。**

### 1.1 `SessionBootstrap`（会话引导/自举机制）是什么？
- **它不是**一种通用的开源标准（如 OAuth2、SAML 等），也**不是** Spring Security 的内置 API。
- **它是 SkillHub 自定义的“被动式会话启动协议”**。
- **大白话解释**：在企业内部网络中，用户只要登录了电脑，浏览器就已经持有了企业 SSO 写入的身份凭证（比如特殊的 Cookie `sso_ticket`）。当用户打开 SkillHub 网页时，前端一旦检测到这个凭证，但在 SkillHub 还没有本地 Session 登录态，前端就会主动发一个 `POST /api/v1/auth/session/bootstrap` 请求给后端，告诉后端：“*我这里有外部的 SSO 凭证，你能不能去校验一下，并帮我‘引导’建立起本地的 SkillHub 会话？*”
- 后端验证通过后，就会无缝地为该用户初始化一个标准的 `HttpSession`，从而完成登录。这是一种为了免去用户手动点击登录而设计的**“无感/被动登录桥接技术”**。

### 1.2 `IdentityBinding`（身份绑定模型）是 Spring Security 里面的技术吗？
- **不是**。它同样是 SkillHub 为了支持**“多渠道登录”**而设计的核心数据库实体。
- **大白话解释**：在企业实际场景中，一个真实的用户（比如小明，在系统里拥有唯一的账户实体 `UserAccount`，内部主键是 `usr_abc123`）可能通过多种方式登录系统：
  - 第一天：在公司用 Windows 域账号 SSO 登录（外部账号名是 `xiaoming`）；
  - 第二天：在公网用绑定的 GitHub 账号登录（外部用户 ID 是 `888888`）；
  - 第三天：在家里用本地注册的用户名/密码登录。
- 为了让这些不同的登录方式最终都能走到小明这同一个 SkillHub 账户上，系统引入了 `IdentityBinding` 表作为**“转换插头/映射表”**。它在数据库里充当桥梁，记录了：
  - `providerCode`：来自哪个渠道（如 `company-sso`，`github` 等）。
  - `subject`：该渠道给小明分配的唯一标识（如域账号 `xiaoming`，GitHub 数字 ID `888888`）。
  - `userId`：小明在 SkillHub 内部的真实主键 ID（`usr_abc123`）。
- **核心工作模式**：
  - **老用户登录**：系统收到外部渠道的登录主键，通过 `IdentityBinding` 映射表“顺藤摸瓜”找到内部真实的 `UserAccount`，加载权限并放行。
  - **新用户首次登录自动注册 (Provisioning)**：系统收到外部渠道的信息，在 `IdentityBinding` 中查无此人。系统会自动在后台新建一个 `UserAccount`（如分配新 ID `usr_xyz789`），然后向 `IdentityBinding` 插入一条记录绑定该外部账号，从而实现“登录即自动注册”。

---

## 2. 核心用户标识与数据模型

在系统设计中，SkillHub 保持了清晰的“干净领域模型”与“多渠道认证绑定”的解耦。整个用户管理系统的表结构与实体主要分为三层：**用户账户实体**、**认证凭证/绑定实体** 和 **权限控制实体**。

```mermaid
erDiagram
    UserAccount ||--o| LocalCredential : "1:0..1 本地密码凭证"
    UserAccount ||--o{ IdentityBinding : "1:N 第三方身份绑定"
    UserAccount ||--o{ UserRoleBinding : "1:N 平台角色关联"
    UserAccount ||--o{ NamespaceMember : "1:N 命名空间成员"
    
    UserAccount {
        string id PK "usr_ 开头的 UUID 字符串"
        string display_name "显示名称/用户名"
        string email "邮箱"
        string avatar_url "头像地址"
        string status "用户状态 (ACTIVE, PENDING, DISABLED, MERGED)"
    }
    
    IdentityBinding {
        Long id PK
        string user_id FK "关联 UserAccount.id"
        string provider_code "供应商 (company-sso, github, gitlab)"
        string subject "第三方唯一账号标识"
        string provider_login "三方用户名"
    }

    LocalCredential {
        string user_id PK, FK "关联 UserAccount.id"
        string username "本地登录唯一用户名 (小写)"
        string password_hash "BCrypt 加密哈希"
        int failed_attempts "登录失败次数"
        timestamp locked_until "锁定截止时间"
    }

    UserRoleBinding {
        Long id PK
        string user_id FK "关联 UserAccount.id"
        Long role_id FK "关联 PlatformRole.id"
    }
```

### 2.1 平台用户主键设计：`UserAccount`
在 [UserAccount.java](file:///Users/sean/repos/skillhub/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/user/UserAccount.java) 中，SkillHub 严格遵循以下规范：
- 用户在全链路的身份标识是**字符串形式的 `userId`**（格式为 `usr_ + UUID`），而非自增 `Long` 整数。
- 外部身份源的 `subject`（如 SSO 的域账号或 GitHub 的 `id`）禁止直接作为系统内的主键，必须经由 `IdentityBinding` 映射到系统内部唯一的 `userId`。

### 2.2 本地凭证与安全防护
在 [LocalCredential.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/local/LocalCredential.java) 中，用于管理通过用户名/密码直接注册并登录的本地用户。为了应对生产环境中的爆破攻击，不仅保存了经过 BCrypt 强度为 12 加密后的密码哈希，还集成了失败次数计数器（`failedAttempts`）和动态锁定截止时间（`lockedUntil`）。

---

## 3. 单点登录（SSO）认证回传后的处理流程

当用户完成 SSO 服务校验后，SSO 将跳转回 SkillHub 并携带 `jwt_ticket`。以下为 SkillHub 在后端“会话引导（Session Bootstrap）”的完整处理流程。

### 3.1 整体时序与处理链路
```mermaid
sequenceDiagram
    autonumber
    actor Client as 浏览器 (Frontend)
    participant Ctrl as SessionBootstrapController
    participant Svc as SessionBootstrapService
    participant SSO as CompanySsoAuthenticator
    participant ClientSso as CompanySsoClient
    participant BindSvc as IdentityBindingService
    participant SessionSvc as PlatformSessionService
    
    Client->>Ctrl: POST /api/v1/auth/session/bootstrap<br/>(携带 jwt_ticket 或 Cookie)
    Ctrl->>Svc: bootstrap("company-sso", request)
    Svc->>SSO: authenticate(request)
    SSO->>SSO: 提取 ticket (Cookie 或 Query Param)
    SSO->>ClientSso: validateTicket(ticket)
    ClientSso-->>SSO: 返回认证通过的 domainAccount (域账号名)
    
    rect rgb(240, 248, 255)
        note over SSO, BindSvc: 获取用户名后，移交 SkillHub 处理
        SSO->>BindSvc: bindOrCreate(claims, UserStatus.ACTIVE)
        alt 首次登录 (无绑定记录)
            BindSvc->>BindSvc: 1. 创建 UserAccount (status = ACTIVE)
            BindSvc->>BindSvc: 2. 创建 IdentityBinding (company-sso + 域账号)
            BindSvc->>BindSvc: 3. GlobalNamespaceMembershipService.ensureMember(userId)
        else 已存在绑定记录
            BindSvc->>BindSvc: 1. 加载现有的 UserAccount 实体
            BindSvc->>BindSvc: 2. 同步最新属性 (如 displayName 等)
        end
        BindSvc->>BindSvc: 4. 查询平台级角色（默认赋予 USER 角色）
        BindSvc-->>SSO: 返回 PlatformPrincipal
    end

    SSO-->>Svc: 返回 PlatformPrincipal
    Svc->>SessionSvc: establishSession(principal, request)
    note over SessionSvc: 重新生成并旋转 SessionID<br/>写入 Spring Security 上下文<br/>持久化至 Redis
    SessionSvc-->>Svc: 完成
    Svc-->>Ctrl: 返回 PlatformPrincipal
    Ctrl-->>Client: 返回 200 OK + AuthMeResponse (建立会话成功)
```

### 3.2 自动注册与状态检查（IdentityBindingService）
在 [IdentityBindingService.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/identity/IdentityBindingService.java) 中，移交后的核心处理逻辑如下：

1. **查找绑定记录**：
   ```java
   IdentityBinding binding = bindingRepo
       .findByProviderCodeAndSubject(claims.provider(), claims.subject())
       .orElse(null);
   ```
2. **首次登录自动注册 (Provisioning)**：
   如果是新用户（即无绑定记录），SkillHub 自动生成一个带有 `usr_` 前缀的 UUID 标识：
   ```java
   user = new UserAccount(
       "usr_" + UUID.randomUUID(),
       claims.providerLogin(),
       claims.email(),
       (String) claims.extra().get("avatar_url")
   );
   user.setStatus(UserStatus.ACTIVE);
   user = userRepo.save(user);
   
   // 关键点：确保加入全局命名空间公共成员组
   globalNamespaceMembershipService.ensureMember(user.getId());
   
   // 建立并持久化第三方身份绑定映射
   binding = new IdentityBinding(user.getId(), claims.provider(), claims.subject(), claims.providerLogin());
   bindingRepo.save(binding);
   ```
3. **老用户登录与同步**：
   如果是已注册用户，系统将实时更新其个人资料（昵称、头像、邮箱等）：
   ```java
   user = userRepo.findById(binding.getUserId())
       .orElseThrow(() -> new IllegalStateException("User not found for binding"));
   user.setDisplayName(claims.providerLogin());
   if (claims.email() != null) user.setEmail(claims.email());
   if (claims.extra().get("avatar_url") != null) {
       user.setAvatarUrl((String) claims.extra().get("avatar_url"));
   }
   user = userRepo.save(user);
   ```
4. **用户状态强阻断**：
   在建立 Session 之前，必须经过用户状态机拦截：
   - 若状态为 `PENDING`，抛出 `AccountPendingException`。
   - 若状态为 `DISABLED`，抛出 `AccountDisabledException`。
5. **构建平台主体（PlatformPrincipal）**：
   查询该用户已有的平台角色代码（通过 `UserRoleBindingRepository`），并强制叠加默认的通用用户角色 `USER`。最终返回一个全系统通用的 `PlatformPrincipal` 记录（包含 `userId`, `displayName`, `email`, `avatarUrl`, `oauthProvider`, `platformRoles`）。

---

## 4. Spring Security 会话的建立与持久化

获得 `PlatformPrincipal` 后，SkillHub 会调用统一的 [PlatformSessionService.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/session/PlatformSessionService.java) 对浏览器 Session 进行配置与托管。

### 4.1 权限转化与认证上下文注入
`PlatformSessionService` 会将 `PlatformPrincipal` 的角色转化为 Spring Security 认识的 `GrantedAuthority` 列表，并放入上下文：
```java
var authorities = principal.platformRoles().stream()
    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
    .toList();
// 将自定义的 PlatformPrincipal 包装进 UsernamePasswordAuthenticationToken
Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, authorities);
```

### 4.2 深度防御：Session 旋转与持久化流程
在持久化会话时，底层做了以下安全与扩展性的关键处理：
```java
private void persist(PlatformPrincipal principal,
                     Authentication authentication,
                     HttpServletRequest request,
                     boolean rotateSessionId) {
    // 1. 设置 SecurityContext 内存上下文
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);

    // 2. 获取并旋转 Session 降低会话固定（Session Fixation）风险
    request.getSession(true);
    if (rotateSessionId) {
        request.changeSessionId();
    }
    
    // 3. 将自定义 Principal 和 SecurityContext 写入 HTTP Session 中
    request.getSession().setAttribute("platformPrincipal", principal);
    request.getSession().setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
}
```
**说明**：
- **`request.changeSessionId()`**：这是防御 Session Fixation（会话固定）攻击的核心机制。在用户由匿名状态升级为认证状态时，强制更换底层的 `JSESSIONID` / `SESSION` 的值，避免黑客利用预先构造好的 SessionID 窃取登录态。
- **Spring Session & Redis 托管**：通过引入 Spring Session，Servlet 的 `HttpSession` 会被 Redis 实现无缝接管（序列化存储在 Redis 中）。任何后续的微服务/后端实例均能无状态地从 Redis 中根据 Cookie 传入的 `SESSION` 值，反序列化还原出 `platformPrincipal` 与 Spring Security 的 `SecurityContext`。

---

## 5. 多认证渠道与鉴权 Filter 的协同架构

在 [SecurityConfig.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/config/SecurityConfig.java) 中，SkillHub 实现了多渠道登录与 API 调用认证的完美集成：

```
[ HTTP 请求 ]
     │
     ├──► 1. 匿名访问/公共路由：RouteSecurityPolicyRegistry 放行
     │
     ├──► 2. API 接口请求 (ClawHub CLI 等带 Bearer 头)：
     │        └──► ApiTokenAuthenticationFilter ──► ApiTokenScopeFilter
     │
     ├──► 3. Web 主动 OAuth2 登录 (/oauth2/authorization/*)：
     │        └──► CustomOAuth2UserService ──► OAuth2LoginSuccessHandler
     │
     ├──► 4. Windows SSO 被动会话引导 (/api/v1/auth/session/bootstrap)：
     │        └──► SessionBootstrapService ──► PlatformSessionService
     │
     └──► 5. 本地用户名密码登录 (/api/v1/auth/local/login)：
              └──► LocalAuthService ──► PlatformSessionService
```

### 5.1 多渠道认证方式横向对比

| 认证渠道 | 触发路径 | 凭证形式 | 转换中介 | 最终 Security Context 状态 |
| :--- | :--- | :--- | :--- | :--- |
| **SSO 引导** | `/api/v1/auth/session/bootstrap` | JWT Ticket (Cookie / Query) | `CompanySsoAuthenticator` + `IdentityBindingService` | 放入 `PlatformPrincipal`，建立 HTTP Session (Redis)，由 `SESSION` Cookie 追踪。 |
| **OAuth2** | `/login/oauth2/code/github` | OAuth2 Authorization Code | `CustomOAuth2UserService` + `OAuth2LoginSuccessHandler` | 将框架的 `OAuth2User` 提取后包装为 `PlatformPrincipal` 并写入 HTTP Session (Redis)。 |
| **本地登录** | `/api/v1/auth/local/login` | JSON (username + password) | `LocalAuthService` + `PlatformSessionService` | 进行 BCrypt 比对，生成 `PlatformPrincipal` 并写入 HTTP Session (Redis)。 |
| **API Token** | `/api/v1/**` (非浏览器) | HTTP Bearer Token | `ApiTokenAuthenticationFilter` | 解析 Bearer Token 并与 `UserAccount` 关联，组装临时 `PlatformPrincipal`，并带上 `SCOPE_xxx` 权限。**无 Session 存储（Stateless）**。 |

---

## 6. 权限控制拦截：平台 RBAC 与 命名空间 ACL 的配合

在认证建立后，SkillHub 分离了**平台管理员层级（RBAC）** 与 **租户/团队层级（Namespace ACL）** 的权限拦截：

### 6.1 平台级 RBAC（Role-Based Access Control）
平台级角色（如 `SUPER_ADMIN`, `SKILL_ADMIN`, `USER_ADMIN`, `AUDITOR`）主要由 Spring Security 机制和 [RbacService.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/rbac/RbacService.java) 协同保障：
- **路由级拦截**：[RouteSecurityPolicyRegistry.java](file:///Users/sean/repos/skillhub/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/policy/RouteSecurityPolicyRegistry.java) 注册了细粒度的 URL 路由所要求的角色及权限。
- **方法级拦截**：在 Controller/Service 层通过 `@PreAuthorize("hasRole('USER_ADMIN')")` 对操作者身份进行拦截。
- **权限展平扩展**：在 `RbacService` 中，如果是 `SUPER_ADMIN`，短路返回数据库中定义的全部权限；否则通过 `RolePermission` 关联查询获取所有角色对应的细粒度权限编码。

### 6.2 命名空间级 ACL（Namespace Member ACL）
对于团队和具体技能包（如 `@my-team/my-skill`）的操作，由于存在跨租户和资源所属关系，不能仅依靠平台级角色判定。
- **关系实体**：[NamespaceMember.java](file:///Users/sean/repos/skillhub/domain/namespace/NamespaceMember.java) 规定了用户在某个 Namespace 内部持有的成员角色（`NamespaceRole`）：`OWNER`（所有者）、`ADMIN`（管理员）、`MEMBER`（成员）。
- **拦截逻辑**：这部分权限并不是由 Spring Security 的 Filter 拦截，而是下沉在 **Domain 层（领域服务层）** 中。例如：
  - 用户发布技能时，`SkillPublishService` 会首先查询该 Namespace 下该用户的 `NamespaceMember.role`。
  - 校验其是否为 `OWNER` 或 `ADMIN` 或有权限的 `MEMBER` 才能进行发布，从而避免平台用户间的越权漏洞（Horizontal Privilege Escalation）。
- **统一规则**：平台超级管理员（`SUPER_ADMIN`）在领域服务层往往拥有“特权绿通道”，可跳过 Namespace 成员验证进行全局维护。
