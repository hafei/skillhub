# DifyEE 运行数据统计全维度与 SQL 实战参考手册

> **文档适用版本**：Dify Enterprise Edition / Dify v1.x 架构  
> **数据源**：PostgreSQL 主业务数据库（`dify` 逻辑库）  
> **代码核验基准**：基于 `upstream/dify-1.11.2` 核心模型与业务层代码 100% 校验

---

## 目录
1. [关键技术规范与注意事项（必读）](#1-关键技术规范与注意事项必读)
2. [维度一：应用运行总览与成功率统计](#2-维度一应用运行总览与成功率统计)
   - 2.1 [单日应用运行明细与成功率（含 2026-08-01 示例）](#21-单日应用运行明细与成功率)
   - 2.2 [历史累计运行数据明细（截止指定日期）](#22-历史累计运行数据明细)
   - 2.3 [全平台总体大盘汇总看板](#23-全平台总体大盘汇总看板)
   - 2.4 ⭐ [【专项】应用历史累计成功运行次数排行（By 应用）](#24-专项应用历史累计成功运行次数排行by-应用)
3. [维度二：插件（Plugin）调用次数与运行统计](#3-维度二插件plugin调用次数与运行统计)
   - 3.1 [各工具插件（Tool Plugin）调用次数与耗时](#31-各工具插件tool-plugin调用次数与耗时)
   - 3.2 [各模型插件（Model Plugin）调用量与 Token 消耗](#32-各模型插件model-plugin调用量与-token-消耗)
   - 3.3 [全平台插件调用排行榜（统一汇总）](#33-全平台插件调用排行榜统一汇总)
   - 3.4 ⭐ [【专项】插件与工具历史累计成功调用次数排行（By 插件 / By Tool）](#34-专项插件与工具历史累计成功调用次数排行by-插件--by-tool)
4. [维度三：团队 / 租户 / 部门资源与成本统计](#4-维度三团队--租户--部门资源与成本统计)
5. [维度四：大模型（LLM）Token 消耗与结构统计](#5-维度四大模型llm-token-消耗与结构统计)
6. [维度五：工作流节点性能瓶颈与异常排查](#6-维度五工作流节点性能瓶颈与异常排查)
7. [维度六：知识库（Dataset / RAG）检索与使用效果](#7-维度六知识库dataset--rag检索与使用效果)
8. [维度七：Chat / Agent 对话应用与终端用户统计](#8-维度七chat--agent-对话应用与终端用户统计)
9. [核心数据表与字段代码校验对照表](#9-核心数据表与字段代码校验对照表)
10. [生产环境执行建议与索引优化](#10-生产环境执行建议与索引优化)

---

## 1. 关键技术规范与注意事项（必读）

### ① 时区处理（Timezone）
* Dify 数据库中的时间字段（如 `created_at`, `updated_at`, `finished_at`）均使用 **UTC 时间**存储，类型为 `TIMESTAMP WITHOUT TIME ZONE`。
* 统计按北京时间（UTC+8）划分时，**必须**使用 `AT TIME ZONE 'Asia/Shanghai'` 进行转换。

### ② 触发来源枚举值（`triggered_from`）
代码定义（`models.enums.WorkflowRunTriggeredFrom`）：
* 正式运行（生产流量）：`'app-run'`（**注意：中间是连字符 `-`，不是下划线 `_`**）
* 画布内调试运行：`'debugging'`
* 其他正式来源：`'webhook'`, `'schedule'`, `'plugin'`, `'rag-pipeline-run'`
* **过滤建议**：若仅统计生产正式调用，过滤条件建议写 `wr.triggered_from = 'app-run'` 或 `wr.triggered_from != 'debugging'`。

### ③ 文本 JSON 字段转换（JSON Casting）
* `workflow_node_executions` 表中的 `inputs`, `outputs`, `process_data`, `execution_metadata` 在 PostgreSQL 中定义为 `TEXT`（`LongText`）。
* 在提取内部 JSON 属性时，**必须显式进行类型转换**，如：`((execution_metadata::json)->'tool_info'->>'provider_id')`，避免直接使用 `->>` 导致语法报错。

---

## 2. 维度一：应用运行总览与成功率统计

数据源：`apps` 表关联 `workflow_runs` 表。

### 2.1 单日应用运行明细与成功率
适用于每日报表，统计每个应用在特定自然日（00:00:00 ~ 23:59:59）的执行量、成功率、耗时和 Token。

```sql
-- 统计指定日期 (2026-08-01) 各应用的运行情况
SELECT 
    a.id AS app_id,
    a.name AS 应用名称,
    a.mode AS 应用类型,
    COUNT(wr.id) AS 总运行次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded') AS 成功次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'failed') AS 失败次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'stopped') AS 中断次数,
    -- 成功率计算 (百分比)
    ROUND(
        (COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded')::NUMERIC / NULLIF(COUNT(wr.id), 0)) * 100, 
        2
    ) || '%' AS 成功率,
    -- 平均运行耗时 (秒)
    ROUND(AVG(wr.elapsed_time)::NUMERIC, 2) AS 平均耗时秒,
    -- P95 耗时 (秒)
    ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY wr.elapsed_time)::NUMERIC, 2) AS P95耗时秒,
    -- 消耗总 Token 数
    COALESCE(SUM(wr.total_tokens), 0) AS 总Token消耗
FROM apps a
JOIN workflow_runs wr ON a.id = wr.app_id
WHERE 
    -- 精确匹配北京时间 2026-08-01 当天
    wr.created_at AT TIME ZONE 'Asia/Shanghai' >= '2026-08-01 00:00:00'
    AND wr.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
    -- 过滤正式运行流量 (排除画布调试)
    AND wr.triggered_from = 'app-run'
GROUP BY a.id, a.name, a.mode
ORDER BY 总运行次数 DESC;
```

---

### 2.2 历史累计运行数据明细
适用于汇报自系统上线起，截止指定日期（如 2026-08-01 23:59:59）的累计历史数据。

```sql
SELECT 
    a.id AS app_id,
    a.name AS 应用名称,
    a.mode AS 应用类型,
    TO_CHAR(a.created_at AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 应用创建时间,
    TO_CHAR(MIN(wr.created_at) AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 首次运行时间,
    TO_CHAR(MAX(wr.created_at) AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 最近运行时间,
    COUNT(wr.id) AS 累计运行次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded') AS 累计成功次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'failed') AS 累计失败次数,
    ROUND(
        (COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded')::NUMERIC / NULLIF(COUNT(wr.id), 0)) * 100, 
        2
    ) || '%' AS 历史成功率,
    ROUND(AVG(wr.elapsed_time)::NUMERIC, 2) AS 平均耗时秒,
    COALESCE(SUM(wr.total_tokens), 0) AS 累计Token消耗
FROM apps a
LEFT JOIN workflow_runs wr ON a.id = wr.app_id 
    AND wr.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
    AND wr.triggered_from = 'app-run'
WHERE 
    a.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY a.id, a.name, a.mode, a.created_at
ORDER BY 累计运行次数 DESC;
```

---

### 2.3 全平台总体大盘汇总看板
汇总全平台应用数、总调用量、平均耗时与 Token 消耗，适合写在汇报材料的顶层总结。

```sql
SELECT 
    COUNT(DISTINCT a.id) AS 历史累计创建应用总数,
    COUNT(DISTINCT wr.app_id) AS 产生实际调用的活跃应用数,
    COUNT(wr.id) AS 历史总运行次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded') AS 历史成功总次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'failed') AS 历史失败总次数,
    ROUND(
        (COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded')::NUMERIC / NULLIF(COUNT(wr.id), 0)) * 100, 
        2
    ) || '%' AS 历史整体成功率,
    ROUND(AVG(wr.elapsed_time)::NUMERIC, 2) AS 总体平均耗时秒,
    COALESCE(SUM(wr.total_tokens), 0) AS 总体累计Token消耗
FROM apps a
LEFT JOIN workflow_runs wr ON a.id = wr.app_id 
    AND wr.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
    AND wr.triggered_from = 'app-run'
WHERE 
    a.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00';
```

---

### 2.4 ⭐ 【专项】应用历史累计成功运行次数排行（By 应用）
**业务目标**：专门针对“成功运行”维度进行统计与排行，展示每个应用历史上成功服务了多少次业务请求。

```sql
SELECT 
    a.id AS app_id,
    a.name AS 应用名称,
    a.mode AS 应用类型,
    -- 核心指标：历史累计成功运行次数
    COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded') AS 累计成功运行次数,
    -- 关联对比指标
    COUNT(wr.id) AS 累计总运行次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'failed') AS 累计失败运行次数,
    ROUND(
        (COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded')::NUMERIC / NULLIF(COUNT(wr.id), 0)) * 100, 
        2
    ) || '%' AS 历史成功率,
    -- 成功运行的平均响应耗时 (秒)
    ROUND(AVG(wr.elapsed_time) FILTER (WHERE wr.status = 'succeeded')::NUMERIC, 2) AS 成功运行平均耗时秒,
    -- 成功运行消耗的总 Token
    COALESCE(SUM(wr.total_tokens) FILTER (WHERE wr.status = 'succeeded'), 0) AS 成功运行Token消耗,
    -- 首次与最近一次成功运行时间
    TO_CHAR(MIN(wr.created_at) FILTER (WHERE wr.status = 'succeeded') AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 首次成功时间,
    TO_CHAR(MAX(wr.created_at) FILTER (WHERE wr.status = 'succeeded') AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 最近成功时间
FROM apps a
JOIN workflow_runs wr ON a.id = wr.app_id
WHERE 
    -- 仅统计正式生产运行 (排除调试)
    wr.triggered_from = 'app-run'
    -- 可选：若需指定截止时间，解开下面注释
    -- AND wr.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY a.id, a.name, a.mode
-- 按成功次数倒序排序
ORDER BY 累计成功运行次数 DESC;
```

---

## 3. 维度二：插件（Plugin）调用次数与运行统计

数据源：`workflow_node_executions`（工具/模型插件）与 `workflow_trigger_logs`（触发器插件）。

### 3.1 各工具插件（Tool Plugin）调用次数与耗时
通过 `workflow_node_executions` 表中 `node_type = 'tool'`，提取 `execution_metadata` 中的 `tool_info` 获取插件标识与工具名称。

```sql
SELECT 
    -- 提取插件 Provider ID（如 google, python_runner 等）
    COALESCE(
        ((execution_metadata::json)->'tool_info'->>'provider_id'),
        ((process_data::json)->>'provider_id'),
        'builtin_or_custom_tool'
    ) AS 插件供应商_ProviderID,
    -- 提取具体的工具方法名称
    title AS 工具节点名称,
    COUNT(*) AS 累计调用次数,
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 成功次数,
    COUNT(*) FILTER (WHERE status = 'failed') AS 失败次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'succeeded')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 成功率,
    ROUND(AVG(elapsed_time)::NUMERIC, 3) AS 平均执行耗时秒,
    ROUND(MAX(elapsed_time)::NUMERIC, 3) AS 最大延迟秒
FROM workflow_node_executions
WHERE 
    node_type = 'tool'
    AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY 插件供应商_ProviderID, 工具节点名称
ORDER BY 累计调用次数 DESC;
```

---

### 3.2 各模型插件（Model Plugin）调用量与 Token 消耗
统计作为模型服务被调用的各个模型插件的调用频次、Token 开销与响应延迟：

```sql
SELECT 
    COALESCE(((process_data::json)->>'model_provider'), 'unknown') AS 模型供应商,
    COALESCE(((process_data::json)->>'model_name'), 'unknown') AS 模型名称,
    COUNT(*) AS 调用次数,
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 成功次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'succeeded')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 成功率,
    COALESCE(SUM(((process_data::json)->'usage'->>'total_tokens')::numeric), 0) AS 消耗Token总量,
    ROUND(AVG(elapsed_time)::NUMERIC, 2) AS 平均耗时秒
FROM workflow_node_executions
WHERE 
    node_type = 'llm'
    AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY 模型供应商, 模型名称
ORDER BY 调用次数 DESC;
```

---

### 3.3 全平台插件调用排行榜（统一汇总）
将工具类插件与模型类插件汇总，生成全平台插件总调用排行榜：

```sql
WITH plugin_calls AS (
    -- 1. 工具插件调用记录
    SELECT 
        COALESCE(((execution_metadata::json)->'tool_info'->>'provider_id'), 'unknown_tool') AS plugin_id,
        'Tool Plugin (工具插件)' AS plugin_type,
        status,
        elapsed_time
    FROM workflow_node_executions
    WHERE node_type = 'tool'
      AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'

    UNION ALL

    -- 2. 模型插件调用记录
    SELECT 
        COALESCE(((process_data::json)->>'model_provider'), 'unknown_model') AS plugin_id,
        'Model Plugin (模型插件)' AS plugin_type,
        status,
        elapsed_time
    FROM workflow_node_executions
    WHERE node_type = 'llm'
      AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
)
SELECT 
    plugin_id AS 插件标识,
    plugin_type AS 插件类别,
    COUNT(*) AS 累计总调用次数,
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 成功次数,
    COUNT(*) FILTER (WHERE status = 'failed') AS 失败次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'succeeded')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 整体成功率,
    ROUND(AVG(elapsed_time)::NUMERIC, 3) AS 平均执行耗时秒
FROM plugin_calls
GROUP BY plugin_id, plugin_type
ORDER BY 累计总调用次数 DESC;
```

---

### 3.4 ⭐ 【专项】插件与工具历史累计成功调用次数排行（By 插件 / By Tool）

#### ① 视角 A：按插件维度聚合（By 插件 / By Provider）
汇总统计每个插件整体历史上成功执行的总次数：

```sql
SELECT 
    COALESCE(
        ((execution_metadata::json)->'tool_info'->>'provider_id'),
        ((process_data::json)->>'provider_id'),
        'builtin_or_custom'
    ) AS 插件ID_Provider,
    -- 核心指标：插件历史累计成功调用次数
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 累计成功调用次数,
    -- 辅助对比指标
    COUNT(*) AS 累计总调用次数,
    COUNT(*) FILTER (WHERE status = 'failed') AS 累计失败调用次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'succeeded')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 历史成功率,
    -- 成功调用的平均耗时 (秒)
    ROUND(AVG(elapsed_time) FILTER (WHERE status = 'succeeded')::NUMERIC, 3) AS 成功调用平均耗时秒,
    -- 首次与最近成功调用时间
    TO_CHAR(MIN(created_at) FILTER (WHERE status = 'succeeded') AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 首次成功时间,
    TO_CHAR(MAX(created_at) FILTER (WHERE status = 'succeeded') AT TIME ZONE 'Asia/Shanghai', 'YYYY-MM-DD HH24:MI') AS 最近成功时间
FROM workflow_node_executions
WHERE 
    node_type = 'tool'
    -- 可选：若需指定截止时间，解开下面注释
    -- AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY 插件ID_Provider
ORDER BY 累计成功调用次数 DESC;
```

#### ② 视角 B：按具体工具动作聚合（By 插件 + By Tool）
细化到某个插件下的各个具体工具方法（例如 `google_search` 插件下的 `search` 工具）：

```sql
SELECT 
    COALESCE(
        ((execution_metadata::json)->'tool_info'->>'provider_id'),
        ((process_data::json)->>'provider_id'),
        'builtin_or_custom'
    ) AS 插件ID_Provider,
    title AS 工具名称_Tool,
    -- 核心指标：具体工具历史累计成功调用次数
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 累计成功调用次数,
    -- 辅助对比指标
    COUNT(*) AS 累计总调用次数,
    COUNT(*) FILTER (WHERE status = 'failed') AS 累计失败调用次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'succeeded')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 历史成功率,
    -- 成功调用的耗时分析 (秒)
    ROUND(AVG(elapsed_time) FILTER (WHERE status = 'succeeded')::NUMERIC, 3) AS 成功调用平均耗时秒,
    ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY elapsed_time) FILTER (WHERE status = 'succeeded')::NUMERIC, 3) AS 成功调用P95耗时秒,
    ROUND(MAX(elapsed_time) FILTER (WHERE status = 'succeeded')::NUMERIC, 3) AS 成功调用最大耗时秒
FROM workflow_node_executions
WHERE 
    node_type = 'tool'
    -- 可选：若需指定截止时间，解开下面注释
    -- AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY 插件ID_Provider, 工具名称_Tool
ORDER BY 累计成功调用次数 DESC;
```

---

## 4. 维度三：团队 / 租户 / 部门资源与成本统计

数据源：`tenants` 关联 `apps` 与 `workflow_runs`。  
**业务场景**：企业内部成本核算（Chargeback）、计算各部门配额消耗。

```sql
SELECT 
    t.id AS 租户ID,
    t.name AS 部门_团队名称,
    t.plan AS 订阅套餐,
    COUNT(DISTINCT a.id) AS 拥有应用数,
    COUNT(wr.id) AS 累计运行次数,
    COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded') AS 成功次数,
    ROUND(
        (COUNT(wr.id) FILTER (WHERE wr.status = 'succeeded')::NUMERIC / NULLIF(COUNT(wr.id), 0)) * 100, 
        2
    ) || '%' AS 成功率,
    COALESCE(SUM(wr.total_tokens), 0) AS Token总消耗量
FROM tenants t
LEFT JOIN apps a ON t.id = a.tenant_id
LEFT JOIN workflow_runs wr ON a.id = wr.app_id 
    AND wr.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
    AND wr.triggered_from = 'app-run'
WHERE 
    t.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY t.id, t.name, t.plan
ORDER BY Token总消耗量 DESC;
```

---

## 5. 维度四：大模型（LLM）Token 消耗与结构统计

数据源：`workflow_node_executions`（`node_type = 'llm'`）。  
**业务场景**：分析 Prompt（输入）与 Completion（输出）结构，评估模型成本。

```sql
SELECT 
    COALESCE(((process_data::json)->>'model_provider'), 'unknown') AS 供应商,
    COALESCE(((process_data::json)->>'model_name'), 'unknown') AS 模型名称,
    COUNT(*) AS 调用次数,
    SUM(((process_data::json)->'usage'->>'total_tokens')::numeric) AS 总Token,
    SUM(((process_data::json)->'usage'->>'prompt_tokens')::numeric) AS 输入Token,
    SUM(((process_data::json)->'usage'->>'completion_tokens')::numeric) AS 输出Token,
    ROUND(
        (SUM(((process_data::json)->'usage'->>'completion_tokens')::numeric) / 
         NULLIF(SUM(((process_data::json)->'usage'->>'total_tokens')::numeric), 0)) * 100,
        2
    ) || '%' AS 输出Token占比,
    ROUND(AVG(elapsed_time)::NUMERIC, 2) AS 平均耗时秒
FROM workflow_node_executions
WHERE 
    node_type = 'llm'
    AND status = 'succeeded'
    AND created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY 供应商, 模型名称
ORDER BY 总Token DESC;
```

---

## 6. 维度五：工作流节点性能瓶颈与异常排查

数据源：`workflow_node_executions`。  
**业务场景**：定位导致整个工作流变慢或失败的具体节点类型（如 RAG 检索、HTTP、代码执行等）。

```sql
SELECT 
    node_type AS 节点类型,
    COUNT(*) AS 节点总执行次数,
    COUNT(*) FILTER (WHERE status = 'succeeded') AS 成功次数,
    COUNT(*) FILTER (WHERE status = 'failed') AS 失败次数,
    ROUND(
        (COUNT(*) FILTER (WHERE status = 'failed')::NUMERIC / NULLIF(COUNT(*), 0)) * 100, 
        2
    ) || '%' AS 节点失败率,
    ROUND(AVG(elapsed_time)::NUMERIC, 3) AS 平均耗时秒,
    ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY elapsed_time)::NUMERIC, 3) AS P95耗时秒,
    ROUND(MAX(elapsed_time)::NUMERIC, 3) AS 最大耗时秒
FROM workflow_node_executions
WHERE 
    created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY node_type
ORDER BY 平均耗时秒 DESC;
```

---

## 7. 维度六：知识库（Dataset / RAG）检索与使用效果

数据源：`datasets`, `documents`, `dataset_queries`。  
**业务场景**：查看各知识库文档规模与被检索热度。

```sql
SELECT 
    d.id AS 知识库ID,
    d.name AS 知识库名称,
    d.provider AS 检索提供商,
    d.indexing_technique AS 索引构建技术,
    COUNT(DISTINCT doc.id) AS 文档总数,
    COUNT(DISTINCT doc.id) FILTER (WHERE doc.indexing_status = 'completed' AND doc.enabled = true) AS 可用文档数,
    COUNT(dq.id) AS 累计被检索查询次数
FROM datasets d
LEFT JOIN documents doc ON d.id = doc.dataset_id AND doc.archived = false
LEFT JOIN dataset_queries dq ON d.id = dq.dataset_id 
    AND dq.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
WHERE 
    d.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
GROUP BY d.id, d.name, d.provider, d.indexing_technique
ORDER BY 累计被检索查询次数 DESC;
```

---

## 8. 维度七：Chat / Agent 对话应用与终端用户统计

数据源：`apps` 关联 `messages`。  
**业务场景**：统计对话型应用（Chat/Agent）的消息量、响应延迟与活跃用户数。

```sql
SELECT 
    a.id AS app_id,
    a.name AS 应用名称,
    a.mode AS 对话模式,
    COUNT(m.id) AS 总对话消息数,
    COUNT(DISTINCT m.conversation_id) AS 产生的会话总数,
    COUNT(DISTINCT m.from_end_user_id) AS 活跃终端用户数,
    ROUND(AVG(m.provider_response_latency)::NUMERIC, 2) AS 平均LLM响应延迟秒,
    COALESCE(SUM(m.message_tokens + m.answer_tokens), 0) AS 对话总Token消耗
FROM apps a
JOIN messages m ON a.id = m.app_id
WHERE 
    m.created_at AT TIME ZONE 'Asia/Shanghai' < '2026-08-02 00:00:00'
    -- 排除开发调试模式的消息 (debugger)
    AND (m.invoke_from != 'debugger' OR m.invoke_from IS NULL)
GROUP BY a.id, a.name, a.mode
ORDER BY 总对话消息数 DESC;
```

---

## 9. 核心数据表与字段代码校验对照表

本节列出上述 SQL 涉及的所有数据库表与模型字段，已对照 Dify 源码完成核验：

| 数据表名 (`__tablename__`) | 核心统计字段 | 数据类型 | 代码模型类与定义文件 | 说明与校验注意点 |
| :--- | :--- | :--- | :--- | :--- |
| **`apps`** | `id`, `name`, `mode`, `tenant_id`, `created_at` | UUID, String, Datetime | `App` (`api/models/model.py`) | `mode` 包括 `workflow`, `advanced-chat`, `chat`, `agent-chat`, `completion` |
| **`workflow_runs`** | `id`, `app_id`, `tenant_id`, `status`, `triggered_from`, `elapsed_time`, `total_tokens`, `created_at` | UUID, String, Float, BigInteger, Datetime | `WorkflowRun` (`api/models/workflow.py`) | `triggered_from = 'app-run'` 代表正式运行；`status` 包含 `succeeded`, `failed`, `stopped`, `running` |
| **`workflow_node_executions`** | `id`, `node_type`, `status`, `elapsed_time`, `execution_metadata`, `process_data`, `created_at` | UUID, String, Float, LongText (JSON) | `WorkflowNodeExecutionModel` (`api/models/workflow.py`) | `execution_metadata` 和 `process_data` 为 Text 类型，SQL 中需转为 `::json` 才能使用 `->` 操作符 |
| **`tenants`** | `id`, `name`, `plan`, `status`, `created_at` | UUID, String, Datetime | `Tenant` (`api/models/account.py`) | 租户/工作区实体，承载部门信息 |
| **`messages`** | `id`, `app_id`, `conversation_id`, `message_tokens`, `answer_tokens`, `provider_response_latency`, `invoke_from`, `from_end_user_id`, `created_at` | UUID, Integer, Float, String, Datetime | `Message` (`api/models/model.py`) | 对话应用消息表，调试时 `invoke_from = 'debugger'` |
| **`datasets`** | `id`, `tenant_id`, `name`, `provider`, `indexing_technique`, `created_at` | UUID, String, Datetime | `Dataset` (`api/models/dataset.py`) | 知识库主表 |
| **`documents`** | `id`, `dataset_id`, `indexing_status`, `enabled`, `archived` | UUID, String, Boolean | `Document` (`api/models/dataset.py`) | 知识库文档明细表 |
| **`dataset_queries`** | `id`, `dataset_id`, `content`, `created_at` | UUID, LongText, Datetime | `DatasetQuery` (`api/models/dataset.py`) | 知识库检索命中记录表 |

---

## 10. 生产环境执行建议与索引优化

1. **利用复合索引进行分区过滤**：
   * `workflow_runs` 表自带 `workflow_run_triggerd_from_idx` (`tenant_id`, `app_id`, `triggered_from`)。在租户或应用级查询时，将 `app_id` / `tenant_id` 与 `triggered_from` 一起作为 WHERE 条件可走索引加速。
2. **大表范围查询优先使用时间裁剪**：
   * 生产环境 `workflow_node_executions` 数据量通常在百万至千万级。执行节点分析 SQL 时，**务必指定明确的时间范围**（如 `created_at >= '2026-08-01' AND created_at < '2026-08-02'`），避免全表扫描。
3. **JSON 解析避免全表遍历**：
   * 在提取 `execution_metadata` 时，先通过 `node_type = 'tool'` 或 `node_type = 'llm'` 做精准预过滤，再进行 `::json` 转换，以大幅降低 CPU 算力消耗。
