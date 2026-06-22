# SkillHub 认证与用户管理二次开发设计文档

本文档详细描述了如何对原始的本地账号密码认证系统进行二次开发，主要包含以下两大改造：
1. **替换原始认证逻辑**：接入企业内部 HTTP 邮件服务，实现邮箱验证码注册与密码重置功能。
2. **新增用户管理后台**：为管理员提供用户的可视化管理界面与底层 API，用于增删改查及角色分配。

---

## 1. 认证模块改造：邮箱验证码注册与重置密码

### 1.1 业务流程设计

为了确保邮箱注册和找回密码过程的安全性，系统将引入**临时令牌/验证码（Verification Code）机制**。

**【注册流程】**
1. **获取验证码**：用户在前端输入企业邮箱，点击“发送验证码”。
2. **调用发件接口**：后端生成一个 6 位随机数字验证码，将其与邮箱绑定存入 Redis（设置 5 分钟过期时间），然后调用企业内部的 HTTP 邮件接口将验证码发送给用户。
3. **提交注册**：用户输入收到的验证码及设定的密码进行注册提交。
4. **验证与落库**：后端校验 Redis 中的验证码是否匹配，若匹配则在 `user_account` 表中创建记录（状态为 `ACTIVE`），并在 `local_auth_account` 中保存加密后的密码。

**【密码重置流程】**
流程与注册类似，区别在于提交阶段系统会校验该邮箱是否已存在 `user_account`，若存在则更新对应 `local_auth_account` 的密码字段。

### 1.2 后端 API 设计 (针对 `LocalAuthController`)

需要在 `com.iflytek.skillhub.auth.local.LocalAuthController` 中新增/修改以下接口：

* `POST /api/v1/auth/local/email-code`
  * **作用**：请求发送邮件验证码。
  * **参数**：`{ "email": "user@company.com", "scene": "REGISTER|RESET" }`
  * **逻辑**：生成验证码，存储到 Redis，通过内部 HTTP 邮件客户端发送。

* `POST /api/v1/auth/local/register-with-code`
  * **作用**：使用邮箱验证码进行注册。
  * **参数**：`{ "email": "user@company.com", "code": "123456", "password": "...", "displayName": "User" }`

* `POST /api/v1/auth/local/reset-password-with-code`
  * **作用**：使用邮箱验证码重置密码。
  * **参数**：`{ "email": "user@company.com", "code": "123456", "newPassword": "..." }`

### 1.3 企业邮件 HTTP 客户端封装

新建 `com.iflytek.skillhub.notification.email.InternalEmailClient`：
```java
@Component
public class InternalEmailClient {
    @Value("${internal.email.api.url}")
    private String apiUrl;

    @Value("${internal.email.api.key}")
    private String apiKey;

    public void sendVerificationCode(String email, String code) {
        // 构建 RestTemplate 请求，调用企业内部 API
    }
}
```

---

## 2. 新增系统管理员用户管理后台

### 2.1 后端 API 设计 (`UserAdminController`)

新建一个供系统管理员使用的控制器（需具备 `PLATFORM_ADMIN` 角色才能访问）：

* `GET /api/v1/admin/users`
  * **作用**：分页查询用户列表（支持按邮箱、昵称、状态搜索）。
  * **返回**：包含 `id`, `email`, `displayName`, `status`, `createdAt` 等。

* `PUT /api/v1/admin/users/{userId}/status`
  * **作用**：更改用户状态（例如：禁用 `DISABLED`、启用 `ACTIVE`）。
  * **参数**：`{ "status": "DISABLED" }`

* `PUT /api/v1/admin/users/{userId}/roles`
  * **作用**：分配平台角色（例如授予普通用户 `PLATFORM_ADMIN` 权限）。

### 2.2 前端 Web 页面重构设计

在现有的 Next.js 结构 (`web/src/app`) 中，需要进行以下修改：

**1. 登录注册页面重构**：
* 路径：`web/src/app/(auth)/login/page.tsx` 和 `web/src/app/(auth)/register/page.tsx`
* 改造：UI 改为支持“输入邮箱 -> 发送验证码（带倒计时按钮） -> 输入密码”的表单模式。将默认的用户名/密码注册表单隐藏或替换。

**2. 新增用户管理面板**：
* 路径：`web/src/app/(admin)/settings/users/page.tsx`
* 页面组件：
  * **数据表格 (DataTable)**：展示用户基本信息及状态。
  * **搜索栏 (SearchBar)**：通过邮箱或昵称快速搜索过滤。
  * **操作列 (Actions)**：提供“禁用账号”、“设为管理员”等操作按钮。
* 权限控制：使用现有的 Auth Context 校验当前用户是否具有 `PLATFORM_ADMIN` 角色，若无则重定向到 `403` 或首页。

---

## 3. 部署与测试

1. **Redis 依赖**：因为验证码功能重度依赖 Redis 的过期策略，二次开发后必须确保 K8s 中的 Redis 容器正常工作。
2. **Mailpit Mock**：测试时，可通过 `deploy/k8s/SECONDARY_DEV_DEPLOY_GUIDE.md` 中的配置，将 `INTERNAL_EMAIL_API_URL` 指向 Mailpit 暴露的测试接口，方便开发时直接在 Mailpit UI 中查收验证码，无需消耗企业真实邮件额度。
