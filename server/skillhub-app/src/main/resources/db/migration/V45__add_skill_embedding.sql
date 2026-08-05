-- Enable pgvector extension if not present
CREATE EXTENSION IF NOT EXISTS vector;

-- Table for storing skill 4096-dimensional embeddings (Qwen3-Embedding-8B)
CREATE TABLE IF NOT EXISTS skill_embedding (
    id BIGSERIAL PRIMARY KEY,
    skill_id BIGINT NOT NULL,
    skill_version_id BIGINT NOT NULL,
    namespace_slug VARCHAR(64) NOT NULL,
    skill_slug VARCHAR(64) NOT NULL,
    embedding_model VARCHAR(64) NOT NULL,
    embedding vector(4096) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_skill_version_model UNIQUE (skill_version_id, embedding_model)
);

-- Lookup index
CREATE INDEX IF NOT EXISTS idx_skill_embedding_lookup ON skill_embedding(skill_id, skill_version_id);
