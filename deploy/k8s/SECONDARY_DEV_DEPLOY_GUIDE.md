# SkillHub 二次开发 Kubernetes 部署指南

本文档是为 **SkillHub 二次开发**（主要重构用户注册登录系统及 Web 页面）定制的 K8s 部署指南。
通过本指南，你可以清晰地了解到在私有/本地环境下，如何将重构后的代码打包镜像、修改 K8s 配置并进行发布，同时也包含了一些关于轻量级开源 BaaS 系统的建议。

---

## 一、系统组件与架构分析

当前 SkillHub 的 K8s 部署包含以下核心业务组件：
1. **`skillhub-web` (前端)**：主要负责 UI 的展示（包括将被重构的登录注册页面和 Logo 替换等），依赖后端的 API。
2. **`skillhub-server` (后端)**：业务核心，包含用户体系（需要接入内部 HTTP 邮箱服务进行注册和密码重置的修改）。
3. **`skillhub-scanner` (扫描器)**：独立的服务，负责对接 LLM 扫描技能，这部分通常不需要改动。
4. **基础设施 (`with-infra`)**：包括 Redis 和 PostgreSQL，可以选择在 K8s 中部署，或直接使用外部集群。

---

## 二、K8s 部署的变动点与不变点

### 1. 必须修改的部分（变动点）

因为代码进行了重构并接入了新的外部依赖，你需要修改以下几个部分的 K8s 配置文件：

#### A. 镜像名称替换
默认官方的镜像是 `ghcr.io/iflytek/skillhub-server` 和 `skillhub-web`。由于你会在本地构建二次开发后的镜像，需要更新镜像地址：
* 修改 `base/backend-deployment.yaml`：将 `image: ghcr.io/iflytek/skillhub-server:edge` 修改为你的镜像（如 `my-registry.local/skillhub-server:v1.0-custom`）
* 修改 `base/frontend-deployment.yaml`：将 `image: ghcr.io/iflytek/skillhub-web:edge` 修改为你的前端镜像。

*注：如果是推送到私有仓库，需要在 K8s 的 Deployment 中增加 `imagePullSecrets`。如果是本地如 Kind/Minikube 集群直接加载镜像，确保 `imagePullPolicy: IfNotPresent` 即可。*

#### B. 新增后端环境变量 (Secret/ConfigMap)
因为后端改为使用公司内部环境的邮箱 HTTP 接口来进行邮件发送（并且测试环境有 Mailpit），必须在 K8s 中将这些配置作为环境变量注入。

* **ConfigMap 改动**（针对非敏感接口地址）：在 `base/configmap.yaml` 中新增内部邮件服务地址：
  ```yaml
  data:
    ...
    internal-email-api-url: "http://your-internal-email-service/api/send"
    # 如果是测试环境，也可以在这里配 Mailpit 接口地址
    mailpit-api-url: "http://mailpit:8025/api/v1/send"
  ```

* **Secret 改动**（针对邮箱服务的认证 Token 等）：在 `base/secret.yaml` 中新增认证密钥：
  ```yaml
  stringData:
    ...
    internal-email-api-key: "your-secret-api-token"
  ```

* **Deployment 注入**：修改 `base/backend-deployment.yaml` 的 `env` 列表，将上面的值注入容器：
  ```yaml
  env:
    - name: INTERNAL_EMAIL_API_URL
      valueFrom:
        configMapKeyRef:
          name: skillhub-config
          key: internal-email-api-url
    - name: INTERNAL_EMAIL_API_KEY
      valueFrom:
        secretKeyRef:
          name: skillhub-secret
          key: internal-email-api-key
  ```

### 2. 固定不变的部分（不需要修改）

为了最小化变更成本，以下部分请**保持原样**：
* **`skillhub-scanner` Deployment**：扫描器逻辑不变。
* **存储声明 (PVC)**：`skillhub-storage-pvc` 以及 DB/Redis 的 PVC。
* **服务发现 (Service)**：后端的 8080，前端的 80，服务名保持不变。
* **路由网关 (Ingress)**：`base/ingress.yaml` 的路由规则 (`/api` 打到后端，`/` 打到前端) 可以直接用。
* **Redis / PostgreSQL 基础设施配置**：使用 `overlays/with-infra` 部署即可。

---

## 三、部署流程演示 (本地测试环境)

1. **构建你的镜像并导入**（以 Kind 为例）：
   ```bash
   # 在代码根目录分别构建前后端
   docker build -t my-registry.local/skillhub-server:custom ./server
   docker build -t my-registry.local/skillhub-web:custom ./web

   # 加载到本地集群
   kind load docker-image my-registry.local/skillhub-server:custom
   kind load docker-image my-registry.local/skillhub-web:custom
   ```
2. **复制并修改 Secret**：
   ```bash
   cp deploy/k8s/base/secret.yaml.example deploy/k8s/base/secret.yaml
   # 编辑 secret.yaml，加入密码和你的邮件服务 API Key
   ```
3. **部署至 K8s**：
   ```bash
   kubectl create namespace skillhub
   # 推荐使用自带基础环境的方式部署
   kubectl apply -k deploy/k8s/overlays/with-infra/
   ```

*(对于 Mailpit 测试环境：由于你不希望把它混在这个项目里，请将 Mailpit 作为外部服务单独部署在 K8s 的 default 命名空间中，并在 Skillhub 的 ConfigMap 中通过 `<service-name>.<namespace>.svc.cluster.local` 的方式访问。)*

---

## 四、轻量级 BaaS 替代方案建议 (针对认证与用户系统)

如果您希望彻底重构用户和认证模块，同时觉得 **Supabase** 太重、不好私有化部署，这里推荐几个非常优秀的轻量级开源替代方案，特别适合用在私有部署和二次开发中：

### 1. PocketBase (强推)
* **特点**：单文件 Go 语言编写，内置 SQLite 数据库、实时订阅功能以及带界面的 Auth/用户管理系统。
* **优点**：极度轻量，几兆的二进制文件就能跑起来。自带完整的用户注册、登录（包含邮箱确认、重置密码的 Hook）。部署在 K8s 仅仅需要一个简单的 PVC 挂载它的 `pb_data` 目录。
* **生态**：具有完整的 JS SDK（适用于你的 Web 端重构）和 API（适用于后端对接）。
* **适用场景**：想要快速丢掉复杂的 Auth 后端逻辑，只需管理少到中等量级的用户。

### 2. Appwrite
* **特点**：也是对标 Firebase / Supabase 的开源 BaaS，基于 Docker 的微服务架构（相比 PocketBase 稍微重一点，但比 Supabase 轻）。
* **优点**：拥有极好的前后端 SDK（完全分离的认证体系）。对 Oauth、魔法链接登录、邮件发送等具有一整套完善的模块配置面板。
* **适用场景**：如果有一定的高可用诉求，并且愿意为 BaaS 配置独立的容器池（数据库、存储）。

### 3. Logto
* **特点**：这是一个专注于 **身份认证 (Identity)** 的现代开源方案，专为开发者设计。基于 Node.js/PostgreSQL。
* **优点**：不是完整的 BaaS（不管数据库和存储），只解决**登录、注册、角色权限 (RBAC)、多租户**。非常适合你的改造需求：它支持连接自定义邮件连接器（你可以轻松把你们公司的 HTTP 邮件接口写成 Logto 的一个连接器插件）。
* **适用场景**：你后端原本的数据库还要用，只打算把**用户登录、注册页、邮件发送**这一块的痛点抽离出去。前端直接对接 Logto 登录框，后端验证 Token。

**选型建议**：如果想要“极简和轻量且什么都有”，选 **PocketBase**。如果只需要“解决复杂的用户注册登录界面与逻辑”，选 **Logto**。
