#!/bin/bash
set -e

echo "=== 真实 PostgreSQL (pgvector/pgvector:pg16) 4096维向量相似度端到端测试 ==="

CONTAINER_NAME=$(docker ps -q -f name=postgres)
if [ -z "$CONTAINER_NAME" ]; then
  echo "错误: 未找到运行中的 PostgreSQL 容器，请先运行 make dev-all 或 docker compose up -d postgres"
  exit 1
fi

echo "1. 检查数据库类型与 pgvector 插件状态..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "SELECT extname, extversion FROM pg_extension WHERE extname = 'vector';"

echo ""
echo "2. 清理旧测试数据，准备向 skill_embedding 表写入 4096 维真实的 Skill 向量数据..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "DELETE FROM skill_embedding WHERE skill_id = 9999;"

# 构建一个标准的 4096 维度测试向量字符串 (例如前10个元素为0.1, 0.2, ..., 0.1, 其余为0.0)
VECTOR_A="[0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0$(printf ', 0.0%.0s' {1..4086})]"
VECTOR_SIMILAR="[0.101, 0.201, 0.301, 0.401, 0.501, 0.601, 0.701, 0.801, 0.901, 1.001$(printf ', 0.0%.0s' {1..4086})]"
VECTOR_DIFFERENT="[-0.1, -0.2, -0.3, -0.4, -0.5, -0.6, -0.7, -0.8, -0.9, -1.0$(printf ', 0.0%.0s' {1..4086})]"

echo "3. 插入已存在的存量 Skill [namespace: @ai-team, slug: pdf-parser-pro, id: 9999] ..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
INSERT INTO skill_embedding (skill_id, skill_version_id, namespace_slug, skill_slug, embedding_model, embedding)
VALUES (9999, 8888, 'ai-team', 'pdf-parser-pro', 'Qwen3-Embedding-8B', '$VECTOR_A');
"

echo ""
echo "4. 【测试一】：用完全相同的向量发起 pgvector 余弦相似度检索 (预期相似度: 1.0000 / 100%)..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
SELECT 
    skill_id, 
    namespace_slug, 
    skill_slug, 
    ROUND((1 - (embedding <=> '$VECTOR_A'::vector))::numeric, 4) AS similarity_score
FROM skill_embedding
WHERE skill_id = 9999;
"

echo ""
echo "5. 【测试二】：用高度相似的重复 Skill 向量发起 pgvector 检索 (预期相似度: > 0.999，触发 > 0.88 拦截卡口)..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
SELECT 
    skill_id, 
    namespace_slug, 
    skill_slug, 
    ROUND((1 - (embedding <=> '$VECTOR_SIMILAR'::vector))::numeric, 4) AS similarity_score
FROM skill_embedding
WHERE skill_id = 9999;
"

echo ""
echo "6. 【测试三】：用完全不同的向量发起 pgvector 检索 (预期相似度: <= 0.0，顺利通过不拦截)..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "
SELECT 
    skill_id, 
    namespace_slug, 
    skill_slug, 
    ROUND((1 - (embedding <=> '$VECTOR_DIFFERENT'::vector))::numeric, 4) AS similarity_score
FROM skill_embedding
WHERE skill_id = 9999;
"

echo ""
echo "7. 清理测试产生的临时数据..."
docker exec -i $CONTAINER_NAME psql -U skillhub -d skillhub -c "DELETE FROM skill_embedding WHERE skill_id = 9999;"

echo ""
echo "=== 物理 PostgreSQL (pgvector/pgvector:pg16) 端到端真实向量检索测试完成！==="
