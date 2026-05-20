# OrbStack 本地 Kubernetes 部署与 API 测试指南

本文档介绍如何在 Mac 本地使用 **OrbStack** 提供的轻量级 Kubernetes (k8s) 环境部署 SkillHub 进行测试，并使用内置的 Swagger / OpenAPI 进行接口调试。

---

## 为什么选择 OrbStack？

在 macOS 上，OrbStack 比 Minikube 或 Kind 更适合本地开发测试，它具备以下两个杀手级特性：
1. **容器与 k8s 共享镜像**：你本地构建的 Docker 镜像会直接在 k8s 中可见，**无需推送至任何镜像仓库**。
2. **零端口转发域名直达**：OrbStack 会自动为集群内的每个 Service 绑定一个本地域名 `http://[service-name].[namespace].orb.local`，你在 macOS 宿主机上可以直接通过该域名访问服务，**无需执行 `kubectl port-forward`**。

---

## 部署步骤

### 1. 确认并切换 OrbStack 运行上下文

1. 确保在 OrbStack 的 **Preferences (偏好设置) -> Kubernetes** 中已启用了 Kubernetes。
2. 在终端中，将 `kubectl` 上下文切换到 OrbStack 环境：
   ```bash
   kubectl config use-context orbstack
   ```
3. 验证是否连接成功：
   ```bash
   kubectl cluster-info
   ```

### 2. 准备本地环境配置文件 (Secret)

1. 进入 k8s 部署配置目录：
   ```bash
   cd deploy/k8s/base
   ```
2. 复制密钥配置文件示例：
   ```bash
   cp secret.yaml.example secret.yaml
   ```
3. 打开并编辑 `secret.yaml`，本地快速测试可直接使用如下配置：
   ```yaml
   apiVersion: v1
   kind: Secret
   metadata:
     name: skillhub-secret
   type: Opaque
   stringData:
     spring-datasource-url: jdbc:postgresql://postgres:5432/skillhub
     spring-datasource-username: skillhub
     spring-datasource-password: change-me
     bootstrap-admin-password: ChangeMe!2026   # 本地管理员初始密码
   ```

### 3. 构建并导入本地镜像（测试本地代码修改）

如果你修改了本地代码并希望立即在 k8s 中查看效果，直接在项目根目录下构建同名 `latest` 镜像。OrbStack 会自动将其提供给本地 k8s：

```bash
# 在项目根目录下执行

# 1. 构建本地后端（Java）镜像
cd server && ./mvnw clean package -DskipTests && docker build -t ghcr.io/iflytek/skillhub-server:latest -f Dockerfile.dev . && cd ..

# 2. 构建本地前端（React）镜像
docker build -t ghcr.io/iflytek/skillhub-web:latest -f web/Dockerfile web

# 3. 构建本地扫描器（Python）镜像
docker build -t ghcr.io/iflytek/skillhub-scanner:latest -f scanner/Dockerfile scanner
```

> [!NOTE]
> 部署文件 `deploy/k8s/base/kustomization.yaml` 中，各服务的默认镜像 Tag 就是 `latest`，且容器 `imagePullPolicy` 设置为 `IfNotPresent`。因此，本地构建的最新镜像会被 k8s 优先且立刻采用。

### 4. 一键执行部署

我们将使用包含内置 PostgreSQL 和 Redis 的 `with-infra` 模式进行一键式本地运行：

1. 创建命名空间：
   ```bash
   kubectl create namespace skillhub
   ```
2. 在项目根目录，运行 Kustomize 部署应用：
   ```bash
   kubectl apply -k deploy/k8s/overlays/with-infra/
   ```
3. 等待所有 Pod 正常启动并处于就绪（Ready）状态：
   ```bash
   kubectl wait --for=condition=ready pod --all -n skillhub --timeout=300s
   ```
   你可以通过以下命令实时监视状态：
   ```bash
   kubectl get pods -n skillhub -w
   ```

---

## 访问与测试接口

得益于 OrbStack 的本地域名解析，你**不需要**做任何 `port-forward`，直接在 Mac 浏览器上访问即可：

### 1. 访问系统服务

* **前端 Web 界面**：[http://skillhub-web.skillhub.orb.local](http://skillhub-web.skillhub.orb.local) (端口为默认 80)
* **后端 API 主页**：[http://skillhub-server.skillhub.orb.local:8080](http://skillhub-server.skillhub.orb.local:8080)
* **扫描器后端**：[http://skillhub-scanner.skillhub.orb.local:8000](http://skillhub-scanner.skillhub.orb.local:8000)

**初次登录说明**：
* 默认管理员账户用户名：`admin`
* 默认密码：你在 `secret.yaml` 中设置的 `bootstrap-admin-password`（若未修改，则为默认的 `ChangeMe!2026`）

---

## Swagger / OpenAPI 接口调试

后端已集成了完整的 Swagger / OpenAPI 支持，并且在 Spring Security 路由规则中**已经配置了免认证匿名放行**。

你可以在本地浏览器中直接访问并使用它：

### 1. Swagger UI 交互式文档页面
查看所有 API 列表并在此界面直接发起请求测试：
* **[http://skillhub-server.skillhub.orb.local:8080/swagger-ui/index.html](http://skillhub-server.skillhub.orb.local:8080/swagger-ui/index.html)**
* 重定向简短地址：
  **[http://skillhub-server.skillhub.orb.local:8080/swagger-ui.html](http://skillhub-server.skillhub.orb.local:8080/swagger-ui.html)**

### 2. OpenAPI 3.0 原始 JSON 数据
用于调试、导入 Postman / ApiFox，或者通过工具链重新生成前端 API 代码：
* **[http://skillhub-server.skillhub.orb.local:8080/v3/api-docs](http://skillhub-server.skillhub.orb.local:8080/v3/api-docs)**

---

## 常用调试与清理指令

* **查看后端 API 容器日志**：
  ```bash
  kubectl logs -l app.kubernetes.io/name=skillhub-server -n skillhub -f
  ```
* **查看扫描器容器日志**：
  ```bash
  kubectl logs -l app.kubernetes.io/name=skillhub-scanner -n skillhub -f
  ```
* **一键清理并释放本地资源**：
  ```bash
  kubectl delete -k deploy/k8s/overlays/with-infra/
  kubectl delete namespace skillhub
  ```
