# Dify / DifyEE 临时文件链接过期排查与物理文件提取运维指南

> [!NOTE]
> **适用场景**：Dify 系统中因预签名 URL（Signed URL）超时过期导致页面/接口返回 `403 Signature Expired` 或文件无法访问，且运维/开发人员需要在排查问题时前往底层存储（MinIO / K8s Pod / PVC）获取原文件的场景。

---

## 一、底层存储原理与映射关系

Dify 中的文件实体在对象存储（如 MinIO）中为**永久保存**。前端访问文件时使用的临时 URL 附带了安全签名与过期时间。

系统将文件主要分为两类：**用户上传/知识库文件** 以及 **工具/代码节点生成文件**。

### 1. 文件类型与存储映射表

| 文件类型 | 常见 URL 形式 | 对应数据库表 | 路径字段 | MinIO 物理存储路径前缀 |
| :--- | :--- | :--- | :--- | :--- |
| **用户上传 / 知识库文件** | `/files/{uuid}/file-preview`<br>`/files/{uuid}/image-preview` | `upload_files` | `key` | `/export/dify_bucket/upload_files/` |
| **工具 / 代码节点生成文件** | `/files/tools/{uuid}.json`<br>`/files/tools/{uuid}.{ext}` | `tool_files` | `file_key` | `/export/dify_bucket/tools/` |

---

### 2. MinIO 物理底层存储结构说明（xl.meta + part.1）

当使用 MinIO 作为对象存储时，在底层物理磁盘（如 `/export/dify_bucket/...`）中，文件并不是以单文件形式呈现，而是存为**同名文件夹**：

```text
/export/dify_bucket/
├── upload_files/tenant_id/
│   └── c3b2a1d0-1234-xxxx.pdf/          <-- 文件夹名称为完整文件名
│       ├── xl.meta                      <-- 对象元数据（HTTP Header、签名等）
│       └── part.1                       <-- 文件的真实 payload 二进制数据（即原文件内容）
└── tools/tenant_id/
    └── 12345678-abcd-xxxx.json/
        ├── xl.meta
        └── part.1                       <-- 真实 JSON 文件内容
```

> [!IMPORTANT]
> - 未经过多段分块上传的一般文件（如文档、图片、JSON），`part.1` 即为原始文件内容。
> - 直接抽取 `part.1` 重命名即可得到目标文件。

---

## 二、文件排查与提取 SOP 标准流程

### 步骤 1：分析 URL 结构并提取文件 UUID

观察过期的文件 URL：
- **场景 A**：`https://dify.domain.com/files/c3b2a1d0-1234-5678-9abc-def012345678/image-preview?timestamp=...`  
  👉 **提取 UUID**：`c3b2a1d0-1234-5678-9abc-def012345678`（判定为 `upload_files` 类型）
- **场景 B**：`https://dify.domain.com/files/tools/12345678-abcd-1234-abcd-123456789abc.json`  
  👉 **提取 UUID**：`12345678-abcd-1234-abcd-123456789abc`（判定为 `tool_files` 类型）

---

### 步骤 2：数据库反查物理存储路径 Key

连接到 Dify 的 PostgreSQL 数据库执行 SQL 查询：

#### 查询用户上传文件（`upload_files`）：
```sql
SELECT id, name, key, size, created_at 
FROM upload_files 
WHERE id = 'c3b2a1d0-1234-5678-9abc-def012345678';
```
> **输出 `key` 示例**：`upload_files/tenant_123/c3b2a1d0-1234-5678-9abc-def012345678.pdf`

#### 查询工具/代码生成文件（`tool_files`）：
```sql
SELECT id, tenant_id, file_key, file_name 
FROM tool_files 
WHERE id = '12345678-abcd-1234-abcd-123456789abc' 
   OR file_key LIKE '%12345678-abcd-1234-abcd-123456789abc%';
```
> **输出 `file_key` 示例**：`tools/tenant_123/12345678-abcd-1234-abcd-123456789abc.json`

---

### 步骤 3：在 MinIO / Pod 中提取文件（三选一）

#### 方式 1：【推荐】命令行快捷提取 `part.1`（免进 Pod，最快）

直接在 K8s 管理节点终端执行 `kubectl cp`，拉取 MinIO 物理盘中的 `part.1` 并重命名为原始文件名：

```bash
# 语法：
# kubectl cp <namespace>/<minio-pod>:/export/<bucket-name>/<key>/part.1 ./<local_filename>

# 示例 1（用户上传文件）：
kubectl cp dify/minio-0:/export/dify_bucket/upload_files/tenant_123/c3b2a1d0-1234-5678-9abc-def012345678.pdf/part.1 ./target_document.pdf

# 示例 2（工具生成 JSON 文件）：
kubectl cp dify/minio-0:/export/dify_bucket/tools/tenant_123/12345678-abcd-1234-abcd-123456789abc.json/part.1 ./tool_output.json
```

---

#### 方式 2：【免查数据库】进入 MinIO Pod 终端直接 `find` 搜索

如果暂时无法连接 PostgreSQL 数据库，可直接在 MinIO Pod 内按 UUID 搜索。

1. **进入 MinIO Pod 终端**：
   ```bash
   kubectl exec -it minio-0 -n dify -- sh
   ```
2. **在 `/export/dify_bucket` 目录下按 UUID 模糊查找**：
   ```bash
   find /export/dify_bucket -name "*12345678-abcd-1234-abcd-123456789abc*"
   ```
   **搜出的物理路径示例**：
   `/export/dify_bucket/tools/tenant_123/12345678-abcd-1234-abcd-123456789abc.json/`

3. **退出 Pod 并复制 `part.1`**：
   ```bash
   kubectl cp dify/minio-0:/export/dify_bucket/tools/tenant_123/12345678-abcd-1234-abcd-123456789abc.json/part.1 ./result.json
   ```

---

#### 方式 3：通过 MinIO Client (`mc`) 导出或 MinIO Web Console

如果是多段上传（包含 `part.1`, `part.2` 等多个分段）：

在 MinIO Pod 内部使用 `mc` 命令自动合并还原导出：
```bash
# 进入 Pod
kubectl exec -it minio-0 -n dify -- sh

# 配置本地别名 (如未配置)
mc alias set local http://localhost:9000 <ACCESS_KEY> <SECRET_KEY>

# 用 mc cp 将完整对象导出到 /tmp
mc cp local/dify_bucket/tools/tenant_123/12345678-abcd-1234-abcd-123456789abc.json /tmp/complete.json

# 退出 Pod 并拷贝到本地
kubectl cp dify/minio-0:/tmp/complete.json ./complete.json
```

---

## 三、常见排查问题与 FAQ

> [!TIP]
> **Q1：如何调整 Dify 预签名 URL 的默认有效时间？**  
> Dify 文件预览/下载链接的超时时间可通过配置 `dify-api` 的环境变量进行调整：
> - `FILES_FORGET_TIMEOUT`：控制文件预签名链接的失效时长（默认通常为 300 秒/3600 秒，可根据需求适当调大）。

> [!WARNING]
> **Q2：如果找不到 `part.1` 只有 `xl.meta` 是怎么回事？**  
> 可能由于上传中断或对象写入失败导致只留下了元数据包。需检查 `dify-api` 或 MinIO 写入日志。

---

## 四、运维极速指令小速记表

```bash
# 1. 查找 MinIO pod 名字
kubectl get pods -n <namespace> -l app.kubernetes.io/name=minio

# 2. 查物理 key 对应的绝对路径
# /export/dify_bucket/<key>/part.1

# 3. 从 MinIO pod 直接拷贝文件出来
kubectl cp <namespace>/<minio-pod>:/export/dify_bucket/<key>/part.1 ./<output_filename>
```
