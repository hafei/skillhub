# Skill 安全扫描漏洞 SQL 查询指南

本文档提供针对 SkillHub 数据库（PostgreSQL）中安全扫描漏洞（`security_audit`）的可读性友好 SQL 查询脚本。

所有的查询脚本已将输出列转换为**直观的中文名称**，并且利用 PostgreSQL 的 `jsonb_array_elements` 将嵌套的 JSON 漏洞数组展开为扁平表格，方便在 DBeaver、Navicat、DataGrip、pgAdmin 或 `psql` 中直接运行与导出。

---

## 1. 数据模型简述

安全扫描相关的核心表关系如下：

```
namespace (命名空间: @{slug})
   └── skill (技能主表: {slug})
        └── skill_version (技能版本: {version})
             └── security_audit (扫描审计表: verdict, max_severity, findings JSONB)
```

- **`security_audit.findings`**：存储漏洞列表的 `jsonb` 数组，每个元素包含 `ruleId`, `severity`, `category`, `title`, `message`, `filePath`, `lineNumber`, `codeSnippet`, `remediation` 等。
- **`security_audit.deleted_at`**：软删除标记（`NULL` 表示有效记录）。

---

## 2. 核心查询脚本

### 场景一：漏洞明细清单（展开每条漏洞 · 最常用）

展平所有的漏洞项，每行对应一个具体的漏洞发现，包含文件定位和修复建议，并按严重等级（CRITICAL > HIGH > MEDIUM > LOW）降序排序。

```sql
SELECT 
    -- 技能与版本标识
    '@' || n.slug || '/' || s.slug AS "技能坐标",
    s.display_name AS "技能名称",
    sv.version AS "版本号",
    
    -- 漏洞严重级别与基本信息
    f->>'severity' AS "严重级别",
    f->>'ruleId' AS "规则标识",
    f->>'title' AS "漏洞标题",
    f->>'category' AS "漏洞分类",
    
    -- 触发位置（格式化为 可直接定位的 路径:行号）
    CASE 
        WHEN f->>'lineNumber' IS NOT NULL THEN (f->>'filePath') || ':' || (f->>'lineNumber')
        ELSE f->>'filePath'
    END AS "文件及代码行号",
    
    -- 漏洞详细描述与修复建议
    f->>'message' AS "详细描述",
    f->>'remediation' AS "修复建议",
    f->>'codeSnippet' AS "可疑代码片段",
    
    -- 扫描元数据
    sa.verdict AS "审计判定",
    sa.is_safe AS "是否安全",
    sa.scanner_type AS "扫描器类型",
    to_char(sa.scanned_at, 'YYYY-MM-DD HH24:MI:SS') AS "扫描时间"
FROM security_audit sa
JOIN skill_version sv ON sa.skill_version_id = sv.id
JOIN skill s ON sv.skill_id = s.id
JOIN namespace n ON s.namespace_id = n.id
CROSS JOIN LATERAL jsonb_array_elements(sa.findings) AS f
WHERE sa.deleted_at IS NULL                    -- 过滤软删除记录
  AND sa.findings_count > 0                    -- 仅查看有漏洞的记录
ORDER BY 
    -- 优先按严重级别从高到低排列
    CASE UPPER(f->>'severity')
        WHEN 'CRITICAL' THEN 1
        WHEN 'HIGH'     THEN 2
        WHEN 'MEDIUM'   THEN 3
        WHEN 'LOW'      THEN 4
        ELSE 5
    END,
    sa.scanned_at DESC;
```

---

### 场景二：每个版本“最新一次扫描”的漏洞明细（避免重复历史扫描干扰）

针对重新扫描过的版本，使用窗口函数过滤历史扫描记录，仅提取**最新批次**扫描出来的漏洞：

```sql
WITH latest_audits AS (
    SELECT 
        sa.*,
        ROW_NUMBER() OVER (
            PARTITION BY sa.skill_version_id 
            ORDER BY sa.created_at DESC
        ) AS rn
    FROM security_audit sa
    WHERE sa.deleted_at IS NULL
)
SELECT 
    '@' || n.slug || '/' || s.slug AS "技能坐标",
    s.display_name AS "技能名称",
    sv.version AS "版本号",
    f->>'severity' AS "严重级别",
    f->>'ruleId' AS "规则标识",
    f->>'title' AS "漏洞标题",
    (f->>'filePath') || COALESCE(':' || (f->>'lineNumber'), '') AS "文件及代码行号",
    f->>'message' AS "详细描述",
    f->>'remediation' AS "修复建议",
    la.verdict AS "审计判定",
    to_char(la.scanned_at, 'YYYY-MM-DD HH24:MI:SS') AS "最新扫描时间"
FROM latest_audits la
JOIN skill_version sv ON la.skill_version_id = sv.id
JOIN skill s ON sv.skill_id = s.id
JOIN namespace n ON s.namespace_id = n.id
CROSS JOIN LATERAL jsonb_array_elements(la.findings) AS f
WHERE la.rn = 1                               -- 仅保留每个版本最新的一条审计记录
  AND la.findings_count > 0
ORDER BY 
    CASE UPPER(f->>'severity')
        WHEN 'CRITICAL' THEN 1
        WHEN 'HIGH'     THEN 2
        WHEN 'MEDIUM'   THEN 3
        WHEN 'LOW'      THEN 4
        ELSE 5
    END,
    la.scanned_at DESC;
```

---

### 场景三：Skill 漏洞统计大盘（按技能汇总各等级漏洞数量）

查看各 Skill 版本的漏洞矩阵分布（统计严重、高危、中危、低危数量）：

```sql
SELECT 
    '@' || n.slug || '/' || s.slug AS "技能坐标",
    s.display_name AS "技能名称",
    sv.version AS "版本号",
    sa.verdict AS "审计判定",
    sa.is_safe AS "是否安全",
    sa.max_severity AS "最高严重级别",
    sa.findings_count AS "漏洞总数",
    
    -- 分级别统计漏洞数量
    COUNT(*) FILTER (WHERE UPPER(f->>'severity') = 'CRITICAL') AS "严重漏洞数(CRITICAL)",
    COUNT(*) FILTER (WHERE UPPER(f->>'severity') = 'HIGH')     AS "高危漏洞数(HIGH)",
    COUNT(*) FILTER (WHERE UPPER(f->>'severity') = 'MEDIUM')   AS "中危漏洞数(MEDIUM)",
    COUNT(*) FILTER (WHERE UPPER(f->>'severity') = 'LOW')      AS "低危漏洞数(LOW)",
    
    to_char(sa.scanned_at, 'YYYY-MM-DD HH24:MI:SS') AS "扫描时间"
FROM security_audit sa
JOIN skill_version sv ON sa.skill_version_id = sv.id
JOIN skill s ON sv.skill_id = s.id
JOIN namespace n ON s.namespace_id = n.id
LEFT JOIN LATERAL jsonb_array_elements(sa.findings) AS f ON TRUE
WHERE sa.deleted_at IS NULL
GROUP BY 
    n.slug, s.slug, s.display_name, sv.version, 
    sa.id, sa.verdict, sa.is_safe, sa.max_severity, sa.findings_count, sa.scanned_at
ORDER BY 
    sa.findings_count DESC, 
    sa.scanned_at DESC;
```

---

### 场景四：高危及严重漏洞专项排查（CRITICAL & HIGH）

专门用于安全合规审查与应急阻断排查：

```sql
SELECT 
    '@' || n.slug || '/' || s.slug AS "技能坐标",
    s.display_name AS "技能名称",
    sv.version AS "版本号",
    sv.status AS "版本状态",
    f->>'severity' AS "严重级别",
    f->>'ruleId' AS "规则标识",
    f->>'title' AS "漏洞标题",
    (f->>'filePath') || COALESCE(':' || (f->>'lineNumber'), '') AS "文件及代码行号",
    f->>'message' AS "详细描述",
    f->>'remediation' AS "修复建议",
    f->>'codeSnippet' AS "可疑代码片段",
    to_char(sa.scanned_at, 'YYYY-MM-DD HH24:MI:SS') AS "扫描时间"
FROM security_audit sa
JOIN skill_version sv ON sa.skill_version_id = sv.id
JOIN skill s ON sv.skill_id = s.id
JOIN namespace n ON s.namespace_id = n.id
CROSS JOIN LATERAL jsonb_array_elements(sa.findings) AS f
WHERE sa.deleted_at IS NULL
  AND UPPER(f->>'severity') IN ('CRITICAL', 'HIGH')
ORDER BY 
    CASE UPPER(f->>'severity')
        WHEN 'CRITICAL' THEN 1
        WHEN 'HIGH'     THEN 2
        ELSE 3
    END,
    sa.scanned_at DESC;
```

---

## 3. 常用过滤条件组合示例

您可以直接在以上 SQL 的 `WHERE` 子句中添加以下过滤条件：

| 查询需求 | SQL 过滤条件 |
| :--- | :--- |
| **按指定命名空间查询** | `AND n.slug = 'global'` |
| **按指定 Skill 查询** | `AND n.slug = 'team-a' AND s.slug = 'data-cleaner'` |
| **按特定规则标识查询** | `AND f->>'ruleId' ILIKE '%INJECTION%'` |
| **按文件路径模式过滤** | `AND f->>'filePath' LIKE '%.py'` |
| **仅查询处于待审核状态的版本** | `AND sv.status = 'PENDING_REVIEW'` |

---

## 4. 关键枚举释义

### 审计判定 (`verdict`)
- `SAFE`: 未检出风险或属于安全状态。
- `SUSPICIOUS`: 存在可疑风险或中低危项，建议人工复核。
- `DANGEROUS`: 检出高危漏洞，存在较高安全风险。
- `BLOCKED`: 检出致命/严重漏洞（Critical），系统已阻断直接发布。

### 严重级别 (`severity`)
- `CRITICAL`: 致命严重（如直接任意命令执行、反弹 shell、硬编码私钥泄漏等）。
- `HIGH`: 高危（如未经校验的文件读写、敏感环境凭证暴露等）。
- `MEDIUM`: 中危（如不安全的默认配置、潜在网络外联等）。
- `LOW`: 低危（如代码风格缺陷、不规范的依赖引用等）。
- `INFO`: 信息提示。
