# 基于 Windows 域账号的内部 SSO 认证服务实现原理

本篇文档旨在阐述公司内部基于 Windows 域账号的单点登录（SSO）认证服务的实现原理、交互时序以及相关接口的设计细节。

---

## 1. 架构与角色概述

在企业内部网络中，单点登录（SSO）系统主要负责统一身份认证，避免用户在不同系统中重复输入凭证。本方案涉及以下四个核心角色：

1. **客户端（浏览器/User Agent）**：用户操作的前端界面。
2. **应用子系统（Custom Service）**：需要接入 SSO 的业务系统（如 `customservice.company.com`）。
3. **SSO 认证中心（SSO Service）**：提供 `/sso/login` 和 `/sso/valid` 接口的统一认证服务。
4. **Windows 域控制器（Active Directory / LDAP & KDC）**：企业内部员工账号密码的凭证源，并提供 Kerberos 密钥分发服务（KDC）。

---

## 2. 认证交互时序图

### 2.1 模式 A：集成 Windows 身份验证（免密登录，如受管 Chrome）

如果客户端满足免密条件，时序如下：

```mermaid
sequenceDiagram
    autonumber
    actor User as 用户 (已登录 Windows 域的电脑)
    participant Chrome as 受管 Chrome 浏览器
    participant Sub as 子系统 (Custom Service)
    participant SSO as SSO 认证中心
    participant DC as 域控制器 (AD & KDC)

    User->>Sub: 1. 访问受限页面 (无本地 Session)
    Sub-->>Chrome: 2. 重定向到 SSO 登录页<br/>(带上 redirecturl=customservice.company.com/valid)
    Chrome->>SSO: 3. 发起请求 /sso/login (无 Authorization 头)
    SSO-->>Chrome: 4. 返回 401 Unauthorized<br/>(携带 WWW-Authenticate: Negotiate)
    note over Chrome: 检测域名在策略白名单中<br/>调用 Windows SSPI 获取票据
    Chrome->>DC: 5. 申请 SSO 服务的 Kerberos 票据
    DC-->>Chrome: 6. 返回服务票据 (Service Ticket)
    Chrome->>SSO: 7. 再次请求 /sso/login<br/>(携带 Authorization: Negotiate <Ticket>)
    note over SSO: 使用 Keytab 解密并校验票据
    rect rgb(240, 248, 255)
        note over SSO: 验证通过，获取域账号，生成 jwt_ticket
    end
    SSO-->>Chrome: 8. 302 重定向到 redirecturl<br/>(带上 ?jwt_ticket=eyjxxx...)
    Chrome->>Sub: 9. 访问 /valid?jwt_ticket=eyjxxx...
    Sub->>SSO: 10. 后端调用 /sso/valid 校验
    SSO-->>Sub: 11. 返回验证结果和用户信息
    Sub-->>Chrome: 12. 建立本地 Session，重定向至业务首页
```

### 2.2 模式 B：常规 Basic 认证（手动输入，如非受管 Firefox）

如果客户端不满足免密条件，流程将降级：

```mermaid
sequenceDiagram
    autonumber
    actor User as 用户
    participant Firefox as 非受管 Firefox 浏览器
    participant Sub as 子系统 (Custom Service)
    participant SSO as SSO 认证中心
    participant DC as 域控制器 (AD / LDAP)

    User->>Sub: 1. 访问受限页面 (无本地 Session)
    Sub-->>Firefox: 2. 重定向到 SSO 登录页
    Firefox->>SSO: 3. 发起请求 /sso/login (无 Authorization 头)
    SSO-->>Firefox: 4. 返回 401 Unauthorized<br/>(携带 WWW-Authenticate: Negotiate, Basic)
    note over Firefox: 域名不在白名单中，不支持 Negotiate<br/>Firefox 选择降级使用 Basic
    note over Firefox: 弹出原生账号密码输入框
    User->>Firefox: 5. 手动输入域账号和密码
    Firefox->>SSO: 6. 再次请求 /sso/login<br/>(携带 Authorization: Basic <Base64>)
    SSO->>DC: 7. 通过 LDAP Bind 验证账号密码
    DC-->>SSO: 8. 验证通过
    rect rgb(240, 248, 255)
        note over SSO: 生成 jwt_ticket
    end
    SSO-->>Firefox: 9. 302 重定向到 redirecturl<br/>(带上 ?jwt_ticket=eyjxxx...)
    Firefox->>Sub: 10. 访问 /valid?jwt_ticket=eyjxxx...
    Sub->>SSO: 11. 后端调用 /sso/valid 校验
    SSO-->>Sub: 12. 返回验证结果 and 用户信息
    Sub-->>Firefox: 13. 建立本地 Session，重定向至业务首页
```

---

## 3. 核心接口实现原理

### 3.1 `/sso/login` 接口

#### A. 接收 Basic 认证
当浏览器请求 `/sso/login` 且使用 Basic 认证时，会携带 HTTP 请求头：
```http
Authorization: Basic <Base64(Domain\Username:Password)>
```
* **解析逻辑**：SSO 服务端拦截该请求，提取并解码，获取用户的 **域账号（Username）** 和 **密码（Password）**。

#### B. 对接 Windows 域账号 (LDAP 认证)
Windows 域控制器（Active Directory）支持通过 **LDAP (Lightweight Directory Access Protocol)** 协议进行访问。SSO 服务端通过 LDAP 绑定（Bind）操作来校验账号密码：
1. 服务端使用企业配置的管理员账号（或直接使用用户提供的凭证）通过 LDAPS（安全 LDAP，端口 636）连接 AD 服务器。
2. 尝试使用用户的域账号 DN（Distinguished Name）或 UPN（User Principal Name，如 `zhangsan@company.com`）以及密码进行连接绑定。
3. 若绑定成功，则说明密码正确，且能进一步读取该用户的部门、邮箱等 LDAP 属性；若绑定失败，则拒绝登录。

#### C. 生成 `jwt_ticket`
认证通过后，SSO 生成一个 JWT（JSON Web Token）作为临时票据（Ticket）：
* **Header（头部）**：声明类型为 JWT，算法通常为 `RS256`（非对称加密）或 `HS256`（对称加密）。
* **Payload（负载）**：包含用户信息（如 `sub: zhangsan`，签发时间 `iat`，过期时间 `exp` 等）。
* **Signature（签名）**：使用 SSO 服务的私钥进行签名，确保 Ticket 无法被篡改。

#### D. 跳转与参数携带
接口读取 `redirecturl` 参数（例如 `customservice.company.com/valid`），将生成的 `jwt_ticket` 拼接在 URL 参数中，执行 **HTTP 302 重定向**：
```http
HTTP/1.1 302 Found
Location: http://customservice.company.com/valid?jwt_ticket=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1c2VyIjoiemhhbmdzYW4iLCJleHAiOjE3MTk4NDAwMDB9...
```

---

### 3.2 `/sso/valid` 接口

子系统在拿到 `jwt_ticket` 后，不能直接在前端信任该数据，需要向 SSO 服务发起后端校验。

#### A. 校验逻辑
子系统的后端服务向 SSO 的 `/sso/valid` 接口发送请求（通常在请求体或 Header 中携带 `jwt_ticket`）。SSO 校验步骤如下：
1. **防篡改校验**：使用 SSO 的公钥（或 HS256 的共享密钥）验证 JWT 的签名是否合法。
2. **时效性校验**：检查 `exp`（过期时间）声明。SSO Ticket 的有效期一般设置得极短（如 30 秒 ~ 5 分钟），仅用于换取子系统的 Session，能有效防止 Ticket 泄露后被长期盗用。
3. **拉黑/防重放校验（可选）**：如果要求更高安全性，可以在 Redis 中记录已校验过的 Ticket，防止同一 Ticket 被多次使用（一次性票据）。

#### B. 响应格式
验证完成后，SSO 返回统一的 JSON 结构：
* 验证成功：
  ```json
  {
    "isvalid": true,
    "user": "zhangsan"
  }
  ```
* 验证失败（Ticket 过期、签名非法等）：
  ```json
  {
    "isvalid": false,
    "user": null
  }
  ```

---

## 4. 集成 Windows 身份验证（IWA）免密登录原理

在域环境（Active Directory）下的 Windows PC 上，如果浏览器和操作系统进行了正确的信赖配置，SSO 系统可以通过 **SPNEGO / Kerberos** 协议实现完全无需手动输入密码的登录体验。

### 4.1 SPNEGO 与 Kerberos 的工作机制

* **SPNEGO (Simple and Protected GSSAPI Negotiation Mechanism)** 是一个标准协议，它允许客户端与服务端协商采用哪种安全机制（通常在 Kerberos 与 NTLM 之间选择，Kerberos 优先级最高）。
* **Kerberos 流程机制**：
  1. 用户启动并登录 Windows 系统时，Windows 已经通过向域控发起 Kerberos 认证，在本地安全子系统（LSASS）中缓存了 **TGT（Ticket Granting Ticket，票据授予票据）**。
  2. 当浏览器接收到服务端的挑战响应 `WWW-Authenticate: Negotiate` 时，它会调用 Windows **SSPI (Security Support Provider Interface)** 接口。
  3. SSPI 会自动使用本地的 TGT，向域控制器的 **KDC（Key Distribution Center）** 发起服务票据申请，为当前访问的 SSO 域名（被标识为 SPN - Service Principal Name）申请一个 **Service Ticket**。
  4. 浏览器获取到该 Ticket 后，通过 Base64 编码，放入 HTTP 请求头的 `Authorization: Negotiate <TicketBase64>` 中发送给 SSO 服务。
  5. SSO 服务使用预先配置的域服务账号 **Keytab** 文件，在本地直接解密验证该 Ticket，提取出当前用户的域账号标识（如 `zhangsan`），即完成认证。

### 4.2 为什么不同浏览器行为不同？

不同浏览器在对待 `WWW-Authenticate: Negotiate` 挑战时的行为，完全取决于其**安全沙箱配置与域名白名单**。

#### A. 受组织管理的 Chrome 浏览器
1. **统一配置（GPO）**：在企业内部，IT 管理员通常会通过 **GPO（Group Policy，组策略）** 或注册表，为所有员工的 Chrome 浏览器统一分发策略配置。
2. **信任域名策略**：组策略中会下发 `AuthServerAllowlist`（身份验证服务器允许列表，即 `*.company.com`）。
3. **免密行为**：当 Chrome 访问 `sso.company.com/sso/login` 时，收到 `WWW-Authenticate: Negotiate`。Chrome 会在白名单中匹配 `sso.company.com`，匹配成功后，它被授权读取本地 Windows 登录凭证（调用 SSPI），自动获取并发送 Kerberos Ticket，从而实现无感登录。

#### B. 未经组织管理的 Firefox 浏览器
1. **缺少策略下发**：未经组织管理的 Firefox 属于“白版”状态，其配置项中没有配置过企业信任的 SSO 域名。
2. **拒绝委派机制**：出于安全考虑，Firefox 默认不会自动将 Windows 本地当前登录者敏感的域票据发送给外部网站。当遇到 `WWW-Authenticate: Negotiate` 时，因域名未在 Firefox 的 `network.negotiate-auth.trusted-uris` 信任列表中，它会直接**忽略并拒绝该握手方式**。
3. **自动降级至 Basic 认证**：
   - SSO 服务端在返回 `401` 时，通常会提供多种认证方式的挑战（如 `WWW-Authenticate: Negotiate` 和 `WWW-Authenticate: Basic`）。
   - Firefox 放弃 Negotiate 方式后，会自动选择降级采用 **Basic 认证** 方案。
   - 此时 Firefox 会弹出浏览器原生的登录凭证框，要求用户手动输入域账号和密码，通过 `/sso/login` 接口进行传统的 LDAP 密码校验。

---

## 5. 安全性考量与优化建议

> [!IMPORTANT]
> 在实际的企业级部署中，为了保障域账号及系统安全，建议引入以下安全加固措施：

1. **全链路 HTTPS**：域账号密码、Kerberos 票据片段和 JWT 均属于敏感信息，SSO 服务与子系统必须全面启用 HTTPS，防止网络抓包和中间人攻击。
2. **重定向白名单（防 Open Redirect 漏洞）**：SSO 的 `/sso/login` 接口应对 `redirecturl` 参数进行域名白名单校验，防止攻击者利用 SSO 服务将用户重定向到钓鱼网站。
3. **Ticket 一次性与短生命周期**：
   - `jwt_ticket` 的有效期（`exp`）应控制在 60 秒以内。
   - SSO 端应通过 Redis 缓存将已验证过的 Ticket 设为失效，确保每个 Ticket **仅能使用一次**。
4. **统一浏览器策略下发**：
   - 确保企业内所有 Chrome 的 `AuthServerAllowlist` 策略均由 GPO 自动分发。
   - 针对 Firefox 浏览器，可以通过企业版策略配置文件 `policies.json` 或修改域主机的 `mozilla.cfg` 强制配置 `Authentication: SPNEGO` 信任域名，使其同样具备免密登录能力。
