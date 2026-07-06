# Windows 域账号 SSO 单点登录集成指南

本文档记录了 SkillHub 与企业内部 Windows 域账号 SSO 单点登录系统（基于域票据验证机制）的集成架构、交互时序及运行流程，供运维部署及后续维护参考。

为了保证开发调试环境的纯净与解耦，**本地开发环境下的模拟 SSO 服务作为一个完全独立的 Python 服务在 9100 端口（避开了 OrbStack 等占用的 9000 端口）进行隔离运行**，避免了放在 8080 端口造成的 Cookie、安全策略及网络请求的交叉污染。

---

## 1. 架构组件概述

SSO 集成方案主要包含四个核心参与方：

1.  **浏览器 (Browser)**：最终用户的交互窗口，持有会话 Cookie 并在各端点间进行 302 重定向跳转。
2.  **SkillHub 前端 (React SPA)**：运行在用户浏览器中的单页应用，主页加载时静默发送 bootstrap 请求探测是否有有效凭证。
3.  **SkillHub 后端 (Spring Boot - 8080)**：提供认证鉴权、会话管理（Spring Session / Redis）、`/valid` 回调端点（由浏览器 302 重定向带票据回访），并在后台向隔离的 SSO 服务发起票据校验。
4.  **独立 Mock SSO 服务 (Python - 9100)**：完全隔离的外部服务，模拟企业认证中心：
    *   在 `/sso/login` 上通过 HTTP Basic Auth 对浏览器弹窗发起账号密码认证。
    *   在 `/sso/valid` 上暴露票据真伪校验接口，返回域账号 `DEV\\username` 信息。

---

## 2. 工作流程图

以下时序图完整展示了 **首次/手动登录（场景 A）** 和 **后续静默登录（场景 B）** 的完整生命周期：

```mermaid
sequenceDiagram
    autonumber
    actor User as 用户
    participant Browser as 浏览器
    participant Web as SkillHub 前端 (React)
    participant Server as SkillHub 后端 (Java - 8080)
    participant SSO as 独立 Mock SSO 服务 (Python - 9100)

    Note over User, SSO: 场景 A：首次登录 / 票据缺失重定向流
    User->>Browser: 1. 访问受保护页面 (如 /dashboard)
    Browser->>Web: 加载 React SPA
    Web->>Server: 2. 静默探测 [POST /api/v1/auth/session/bootstrap] (无 Cookie)
    Server-->>Web: 3. 返回 401 Unauthorized (未登录态)
    Web-->>User: 4. 展示登录页面 (已破除死循环)
    User->>Web: 5. 点击 "SSO 登录" 按钮 (显示为“中欧单点登录”)
    Web->>Browser: 6. 浏览器跳转至后端回调入口 [window.location.href = /valid?returnTo=...]
    Browser->>Server: 7. 请求回调端点 [GET /valid] (无 ticket 参数)
    Note over Server: 检测到无票据且未登录，生成回调 callbackUrl (指向 8080/valid)<br/>将 callbackUrl 进行多层 URL 编码
    Server-->>Browser: 8. 返回 302 重定向至独立 SSO 登录页 [http://localhost:9100/sso/login?redirecturl=...]
    Browser->>SSO: 9. 浏览器自动跳转至 9100 端口请求登录
    Note over SSO: 未检测到 Authorization 凭证<br/>返回 401 Unauthorized 并附带 WWW-Authenticate 挑战头
    SSO-->>Browser: 10. 触发浏览器原生 Basic Auth 弹窗
    User->>Browser: 11. 在弹窗中输入账号密码 (例如：alice / 任意密码) 并确认
    Browser->>SSO: 12. 携带 Basic Auth 头重新请求 /sso/login
    Note over SSO: 1. 自动 Base64 解码提取用户名 "alice"<br/>2. 生成对应的 ticket: mock_jwt_ticket_alice
    SSO-->>Browser: 13. 返回 302 重定向到 SkillHub 回调地址 [http://localhost:8080/valid?jwt_ticket=mock_jwt_ticket_alice&returnTo=...]
    Browser->>Server: 14. 带着 ticket 访问后端回调接口
    Server->>SSO: 15. 后台校验票据接口 [GET http://localhost:9100/sso/valid?jwt_ticket=...]
    SSO-->>Server: 16. 返回校验结果 {"isvalid": "true", "user": "DEV\\alice"}
    Note over Server: 1. 剥离 Windows 域前缀，提取纯用户名 "alice"<br/>2. 注册/绑定本地用户，建立 Web 会话 (Session)<br/>3. 将票据写入 HttpOnly Cookie (sso_ticket)
    Server-->>Browser: 17. 302 带着 SESSION/XSRF/sso_ticket 重定向回目标页 [http://localhost:3000/dashboard/publish]
    Browser->>Web: 18. 加载受保护页面 (登录成功)

    Note over User, SSO: 场景 B：后续访问 / 静默会话引导流 (无感知)
    User->>Browser: 1. 重新打开浏览器访问 [http://localhost:3000] (SESSION 已过期)
    Browser->>Web: 加载 React SPA
    Web->>Server: 2. 静默探测 [POST /api/v1/auth/session/bootstrap] (自动携带 sso_ticket)
    Note over Server: 发现请求无 SESSION，但含有有效 sso_ticket Cookie<br/>在后台向 9100 端口 SSO 服务发起校验并自动重建会话
    Server->>SSO: 3. 校验票据接口 [GET http://localhost:9100/sso/valid?jwt_ticket=...]
    SSO-->>Server: 4. 返回合法有效性
    Server-->>Web: 5. 自动返回 200 OK 并附加登录用户信息 (如 {"displayName": "alice"})
    Web-->>User: 6. 界面无任何跳转，直接呈现登录态 (静默完成)
```

---

## 3. 运行与调试指南

### 3.1 启动后端及独立 Mock SSO 服务

1.  **启动后端服务器**（自动根据 `application-local.yml` 绑定 SSO 服务端点为 `http://localhost:9100`）：
    ```bash
    make dev-server-restart
    ```
2.  **启动隔离的 Mock SSO 认证服务**（在后台监听 `9100` 端口）：
    ```bash
    make dev-mock-sso
    ```

### 3.2 联调测试步骤

您可以使用 `curl` 对流程进行模拟调试验证：

```bash
# 1. 触发登录（无凭证，将收到 401 挑战和 Www-Authenticate 头）
curl -i "http://localhost:9100/sso/login?redirecturl=http://localhost:8080/valid"

# 2. 模拟弹窗输入用户名密码（例如用 alice），将收到 302 重定向至 8080/valid 带着 ticket
curl -u alice:password -i "http://localhost:9100/sso/login?redirecturl=http://localhost:8080/valid"

# 3. 带票据回访 SkillHub 回调建立 Session 并写入凭证 Cookie
curl -c sso_cookies.txt -i "http://localhost:8080/valid?jwt_ticket=mock_jwt_ticket_alice&returnTo=/dashboard/publish"

# 4. 后台静默探测，验证会话已被后台无缝建立，且 displayname 成功剥离域前缀剩下纯用户名
curl -b sso_cookies.txt -i -X POST \
  -H "Content-Type: application/json" \
  -H "X-XSRF-TOKEN: <Step-3-Cookie-XSRF-TOKEN>" \
  -d '{"provider":"zofund-sso"}' \
  http://localhost:8080/api/v1/auth/session/bootstrap
```
