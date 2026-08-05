package com.iflytek.skillhub.service.similarity;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import com.iflytek.skillhub.domain.skill.metadata.SkillMetadata;
import com.iflytek.skillhub.domain.skill.similarity.SkillSimilarityConflictException;
import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import com.iflytek.skillhub.infrastructure.similarity.OpenAiEmbeddingClient;
import com.iflytek.skillhub.infrastructure.similarity.SimilaritySearchResultProjection;
import com.iflytek.skillhub.infrastructure.similarity.SkillEmbeddingJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

class SkillSimilarityCheckerTest {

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
    void testValidateSimilarityPassesWhenScoreBelowThreshold() {
        float[] mockVector = new float[4096];
        when(embeddingClient.generateEmbedding(anyString())).thenReturn(mockVector);

        SimilaritySearchResultProjection match = Mockito.mock(SimilaritySearchResultProjection.class);
        when(match.getSimilarityScore()).thenReturn(0.75); // Below threshold 0.88
        when(embeddingRepository.findTopSimilar(anyString(), anyString(), any(), anyInt()))
                .thenReturn(List.of(match));

        List<PackageEntry> entries = List.of(new PackageEntry("SKILL.md", "# Test Skill".getBytes(StandardCharsets.UTF_8), 10, "text/markdown"));
        SkillMetadata metadata = new SkillMetadata("Test Skill", "Test Description", "1.0.0", java.util.List.of(), "", null);

        assertDoesNotThrow(() -> checker.validateSimilarity(entries, metadata, 1L));
    }

    @Test
    void testValidateSimilarityThrowsConflictWhenScoreExceedsThreshold() {
        float[] mockVector = new float[4096];
        when(embeddingClient.generateEmbedding(anyString())).thenReturn(mockVector);

        SimilaritySearchResultProjection match = Mockito.mock(SimilaritySearchResultProjection.class);
        when(match.getNamespaceSlug()).thenReturn("test-namespace");
        when(match.getSkillSlug()).thenReturn("existing-skill");
        when(match.getSimilarityScore()).thenReturn(0.95); // Exceeds threshold 0.88
        when(embeddingRepository.findTopSimilar(anyString(), anyString(), any(), anyInt()))
                .thenReturn(List.of(match));

        List<PackageEntry> entries = List.of(new PackageEntry("SKILL.md", "# Test Skill".getBytes(StandardCharsets.UTF_8), 10, "text/markdown"));
        SkillMetadata metadata = new SkillMetadata("Test Skill", "Test Description", "1.0.0", java.util.List.of(), "", null);

        SkillSimilarityConflictException ex = assertThrows(
                SkillSimilarityConflictException.class,
                () -> checker.validateSimilarity(entries, metadata, 1L)
        );

        assertEquals("test-namespace", ex.getNamespaceSlug());
        assertEquals("existing-skill", ex.getSkillSlug());
        assertEquals(0.95, ex.getSimilarityScore());
    }
}
