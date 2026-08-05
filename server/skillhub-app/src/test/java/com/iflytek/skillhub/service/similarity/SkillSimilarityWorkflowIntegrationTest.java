package com.iflytek.skillhub.service.similarity;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import com.iflytek.skillhub.domain.skill.metadata.SkillMetadata;
import com.iflytek.skillhub.domain.skill.similarity.SkillSimilarityConflictException;
import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import com.iflytek.skillhub.infrastructure.similarity.OpenAiEmbeddingClient;
import com.iflytek.skillhub.infrastructure.similarity.SimilaritySearchResultProjection;
import com.iflytek.skillhub.infrastructure.similarity.SkillEmbeddingEntity;
import com.iflytek.skillhub.infrastructure.similarity.SkillEmbeddingJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SkillSimilarityWorkflowIntegrationTest {

    private SkillSimilarityProperties properties;
    private OpenAiEmbeddingClient embeddingClient;
    private SkillEmbeddingJpaRepository embeddingRepository;
    private SkillSimilarityChecker checker;

    @BeforeEach
    void setUp() {
        properties = new SkillSimilarityProperties();
        properties.setEnabled(true);
        properties.setMode(SkillSimilarityProperties.SimilarityMode.ENFORCE);
        properties.setThreshold(0.88);
        properties.setTopK(5);

        embeddingClient = Mockito.mock(OpenAiEmbeddingClient.class);
        embeddingRepository = Mockito.mock(SkillEmbeddingJpaRepository.class);

        checker = new SkillSimilarityChecker(properties, embeddingClient, embeddingRepository);
    }

    @Test
    @DisplayName("测试存量/已发布 Skill 向量化存储流程")
    void testSaveSkillEmbeddingForStockOrPublishedSkill() {
        float[] mockVector = new float[]{0.1f, 0.2f, 0.3f};
        when(embeddingClient.generateEmbedding(anyString())).thenReturn(mockVector);

        List<PackageEntry> entries = List.of(
                new PackageEntry("SKILL.md", "# Existing Skill\nDescription of stock skill".getBytes(StandardCharsets.UTF_8), 50, "text/markdown")
        );
        SkillMetadata metadata = new SkillMetadata("Stock Skill", "Existing skill description", "1.0.0", java.util.List.of(), "", null);

        // 执行向量化存储
        checker.saveSkillEmbedding(100L, 200L, "global", "stock-skill", entries, metadata);

        // 验证持久化 repository 收到持久化实体
        verify(embeddingRepository).insertOrUpdateEmbedding(
                eq(100L),
                eq(200L),
                eq("global"),
                eq("stock-skill"),
                eq("Qwen3-Embedding-8B"),
                eq("[0.1, 0.2, 0.3]")
        );
    }

    @Test
    @DisplayName("测试重复 Skill 上传拦截 (相似度超过阈值抛出 409 异常)")
    void testUploadDuplicateSkillInterception() {
        float[] mockVector = new float[]{0.1f, 0.2f, 0.3f};
        when(embeddingClient.generateEmbedding(anyString())).thenReturn(mockVector);

        // 模拟 PostgreSQL pgvector 查出相似度 96.5% 的已存在 Skill
        SimilaritySearchResultProjection match = mock(SimilaritySearchResultProjection.class);
        when(match.getSkillId()).thenReturn(100L);
        when(match.getNamespaceSlug()).thenReturn("team-alpha");
        when(match.getSkillSlug()).thenReturn("original-duplicated-skill");
        when(match.getSimilarityScore()).thenReturn(0.965);

        when(embeddingRepository.findTopSimilar(anyString(), anyString(), eq(101L), anyInt()))
                .thenReturn(List.of(match));

        List<PackageEntry> duplicateEntries = List.of(
                new PackageEntry("SKILL.md", "# Duplicated Skill\nCopied from original".getBytes(StandardCharsets.UTF_8), 50, "text/markdown")
        );
        SkillMetadata duplicateMetadata = new SkillMetadata("Duplicated Skill", "Copied from original", "1.0.0", java.util.List.of(), "", null);

        // 验证上传时阻断并抛出异常
        SkillSimilarityConflictException conflict = assertThrows(
                SkillSimilarityConflictException.class,
                () -> checker.validateSimilarity(duplicateEntries, duplicateMetadata, 101L)
        );

        assertEquals("error.skill.similarity.conflict", conflict.messageCode());
        assertEquals("team-alpha", conflict.getNamespaceSlug());
        assertEquals("original-duplicated-skill", conflict.getSkillSlug());
        assertEquals(0.965, conflict.getSimilarityScore());
    }

    @Test
    @DisplayName("测试同一 Skill 升级迭代时的防误杀隔离机制")
    void testSelfVersionUpdateDoesNotTriggerInterception() {
        float[] mockVector = new float[]{0.1f, 0.2f, 0.3f};
        when(embeddingClient.generateEmbedding(anyString())).thenReturn(mockVector);

        // SQL 查询传入 currentSkillId = 100L，不会将自己的历史版本装入返回列表
        when(embeddingRepository.findTopSimilar(anyString(), anyString(), eq(100L), anyInt()))
                .thenReturn(List.of()); // 排除自身的历史版本

        List<PackageEntry> v2Entries = List.of(
                new PackageEntry("SKILL.md", "# My Skill v2.0\nUpdated version".getBytes(StandardCharsets.UTF_8), 50, "text/markdown")
        );
        SkillMetadata v2Metadata = new SkillMetadata("My Skill", "Updated version", "2.0.0", java.util.List.of(), "", null);

        // 验证自身升版不会拦截，顺利放行
        assertDoesNotThrow(() -> checker.validateSimilarity(v2Entries, v2Metadata, 100L));
    }
}
