package com.iflytek.skillhub.infrastructure.similarity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "skill_embedding")
public class SkillEmbeddingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "skill_id", nullable = false)
    private Long skillId;

    @Column(name = "skill_version_id", nullable = false)
    private Long skillVersionId;

    @Column(name = "namespace_slug", nullable = false, length = 64)
    private String namespaceSlug;

    @Column(name = "skill_slug", nullable = false, length = 64)
    private String skillSlug;

    @Column(name = "embedding_model", nullable = false, length = 64)
    private String embeddingModel;

    @Column(name = "embedding", nullable = false, columnDefinition = "vector(4096)")
    private String embedding;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public SkillEmbeddingEntity() {
    }

    public SkillEmbeddingEntity(Long skillId, Long skillVersionId, String namespaceSlug, String skillSlug, String embeddingModel, String embedding) {
        this.skillId = skillId;
        this.skillVersionId = skillVersionId;
        this.namespaceSlug = namespaceSlug;
        this.skillSlug = skillSlug;
        this.embeddingModel = embeddingModel;
        this.embedding = embedding;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getSkillId() {
        return skillId;
    }

    public void setSkillId(Long skillId) {
        this.skillId = skillId;
    }

    public Long getSkillVersionId() {
        return skillVersionId;
    }

    public void setSkillVersionId(Long skillVersionId) {
        this.skillVersionId = skillVersionId;
    }

    public String getNamespaceSlug() {
        return namespaceSlug;
    }

    public void setNamespaceSlug(String namespaceSlug) {
        this.namespaceSlug = namespaceSlug;
    }

    public String getSkillSlug() {
        return skillSlug;
    }

    public void setSkillSlug(String skillSlug) {
        this.skillSlug = skillSlug;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public String getEmbedding() {
        return embedding;
    }

    public void setEmbedding(String embedding) {
        this.embedding = embedding;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
