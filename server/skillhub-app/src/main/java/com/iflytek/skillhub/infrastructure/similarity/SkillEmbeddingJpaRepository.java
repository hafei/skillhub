package com.iflytek.skillhub.infrastructure.similarity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SkillEmbeddingJpaRepository extends JpaRepository<SkillEmbeddingEntity, Long> {

    Optional<SkillEmbeddingEntity> findBySkillVersionIdAndEmbeddingModel(Long skillVersionId, String embeddingModel);

    @Query(value = """
        SELECT 
            skill_id AS skillId, 
            skill_version_id AS skillVersionId, 
            namespace_slug AS namespaceSlug, 
            skill_slug AS skillSlug, 
            (1 - (embedding <=> CAST(:queryVector AS vector))) AS similarityScore
        FROM skill_embedding
        WHERE embedding_model = :model
          AND (:currentSkillId IS NULL OR skill_id != :currentSkillId)
        ORDER BY embedding <=> CAST(:queryVector AS vector) ASC
        LIMIT :topK
        """, nativeQuery = true)
    List<SimilaritySearchResultProjection> findTopSimilar(
        @Param("queryVector") String queryVector,
        @Param("model") String model,
        @Param("currentSkillId") Long currentSkillId,
        @Param("topK") int topK
    );
    @Query(value = """
        SELECT sv.id AS versionId, sv.skill_id AS skillId,
               n.slug AS namespaceSlug, s.slug AS skillSlug
        FROM skill_version sv
        JOIN skill s ON sv.skill_id = s.id
        JOIN namespace n ON s.namespace_id = n.id
        WHERE sv.status = 'PUBLISHED'
          AND NOT EXISTS (
              SELECT 1 FROM skill_embedding se 
              WHERE se.skill_version_id = sv.id 
                AND se.embedding_model = :embeddingModel
          )
        ORDER BY sv.id ASC
        LIMIT :limit
        """, nativeQuery = true)
    List<UnvectorizedSkillProjection> findUnvectorizedSkills(
            @Param("embeddingModel") String embeddingModel,
            @Param("limit") int limit
    );

    @Modifying
    @Query(value = """
        INSERT INTO skill_embedding 
        (created_at, updated_at, skill_id, skill_version_id, namespace_slug, skill_slug, embedding_model, embedding) 
        VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, :skillId, :skillVersionId, :namespaceSlug, :skillSlug, :embeddingModel, CAST(:embedding AS vector))
        ON CONFLICT (skill_version_id, embedding_model) 
        DO UPDATE SET embedding = EXCLUDED.embedding, updated_at = CURRENT_TIMESTAMP
        """, nativeQuery = true)
    void insertOrUpdateEmbedding(
            @Param("skillId") Long skillId,
            @Param("skillVersionId") Long skillVersionId,
            @Param("namespaceSlug") String namespaceSlug,
            @Param("skillSlug") String skillSlug,
            @Param("embeddingModel") String embeddingModel,
            @Param("embedding") String embedding
    );

    @Modifying
    @Query(value = "DELETE FROM skill_embedding WHERE skill_id = :skillId", nativeQuery = true)
    void deleteBySkillId(@Param("skillId") Long skillId);

    @Modifying
    @Query(value = "DELETE FROM skill_embedding WHERE skill_version_id = :skillVersionId", nativeQuery = true)
    void deleteBySkillVersionId(@Param("skillVersionId") Long skillVersionId);
}
