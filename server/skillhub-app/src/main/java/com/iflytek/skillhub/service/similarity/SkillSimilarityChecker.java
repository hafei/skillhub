package com.iflytek.skillhub.service.similarity;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import com.iflytek.skillhub.domain.skill.metadata.SkillMetadata;
import com.iflytek.skillhub.domain.skill.similarity.SkillSimilarityConflictException;
import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import com.iflytek.skillhub.domain.skill.validation.SkillSimilarityValidatorPort;
import com.iflytek.skillhub.infrastructure.similarity.OpenAiEmbeddingClient;
import com.iflytek.skillhub.infrastructure.similarity.SkillEmbeddingEntity;
import com.iflytek.skillhub.infrastructure.similarity.SkillEmbeddingJpaRepository;
import com.iflytek.skillhub.infrastructure.similarity.SimilaritySearchResultProjection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.iflytek.skillhub.domain.skill.SkillFile;
import com.iflytek.skillhub.domain.skill.SkillFileRepository;
import com.iflytek.skillhub.infrastructure.similarity.UnvectorizedSkillProjection;
import com.iflytek.skillhub.storage.ObjectStorageService;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.InputStream;

import org.springframework.transaction.annotation.Transactional;

@Service
public class SkillSimilarityChecker implements SkillSimilarityValidatorPort {

    private static final Logger log = LoggerFactory.getLogger(SkillSimilarityChecker.class);

    private final SkillSimilarityProperties properties;
    private final OpenAiEmbeddingClient embeddingClient;
    private final SkillEmbeddingJpaRepository embeddingRepository;
    private final SkillFileRepository skillFileRepository;
    private final ObjectStorageService storageService;

    public SkillSimilarityChecker(
            SkillSimilarityProperties properties,
            OpenAiEmbeddingClient embeddingClient,
            SkillEmbeddingJpaRepository embeddingRepository) {
        this(properties, embeddingClient, embeddingRepository, null, null);
    }

    @Autowired
    public SkillSimilarityChecker(
            SkillSimilarityProperties properties,
            OpenAiEmbeddingClient embeddingClient,
            SkillEmbeddingJpaRepository embeddingRepository,
            @Autowired(required = false) SkillFileRepository skillFileRepository,
            @Autowired(required = false) ObjectStorageService storageService) {
        this.properties = properties;
        this.embeddingClient = embeddingClient;
        this.embeddingRepository = embeddingRepository;
        this.skillFileRepository = skillFileRepository;
        this.storageService = storageService;
    }

    /**
     * Check skill similarity against existing skills during upload/publish.
     * Intercepts publish process if similarity score exceeds configured threshold.
     */
    @Override
    public void validateSimilarity(List<PackageEntry> entries, SkillMetadata metadata, Long currentSkillId) {
        if (!properties.isEnabled() || properties.getMode() == SkillSimilarityProperties.SimilarityMode.OFF) {
            return;
        }

        // 1. Build 32K composite text from Metadata and SKILL.md content
        String textToEmbed = buildFullInputText(entries, metadata);

        // 2. Generate embedding vector via OpenAI compatible API (with graceful fallback on exception)
        float[] queryVector;
        try {
            queryVector = embeddingClient.generateEmbedding(textToEmbed);
        } catch (Exception e) {
            log.warn("[SimilarityCheck] Embedding service unavailable, falling back and allowing publish. Error: {}", e.getMessage());
            return;
        }

        // 3. Query PostgreSQL pgvector for top-K similar embeddings
        String vectorString = Arrays.toString(queryVector);
        List<SimilaritySearchResultProjection> topMatches = embeddingRepository.findTopSimilar(
                vectorString,
                properties.getOpenai().getModel(),
                currentSkillId,
                properties.getTopK()
        );

        if (topMatches.isEmpty()) {
            log.info("[SimilarityCheck] Target: [{}], No existing skill vector records found to compare.", metadata.name());
            return;
        }

        SimilaritySearchResultProjection match = topMatches.get(0);
        double score = match.getSimilarityScore() != null ? match.getSimilarityScore() : 0.0;
        double threshold = properties.getThreshold();
        double scorePercent = score * 100;
        double thresholdPercent = threshold * 100;

        log.info("[SimilarityCheck] Package: [{}], Top match: [@{}/{}], Score: {}% (Threshold: {}%)",
                metadata.name(), match.getNamespaceSlug(), match.getSkillSlug(),
                String.format("%.2f", scorePercent), String.format("%.2f", thresholdPercent));

        if (score >= threshold) {
            log.warn("[SimilarityCheck] INTERCEPTED! Package [{}] similarity {}% breached threshold {}% with [@{}/{}]",
                    metadata.name(), String.format("%.2f", scorePercent), String.format("%.2f", thresholdPercent),
                    match.getNamespaceSlug(), match.getSkillSlug());

            if (properties.getMode() == SkillSimilarityProperties.SimilarityMode.ENFORCE) {
                throw new SkillSimilarityConflictException(match.getNamespaceSlug(), match.getSkillSlug(), score);
            } else if (properties.getMode() == SkillSimilarityProperties.SimilarityMode.DRY_RUN) {
                log.warn("[DRY_RUN] Interception skipped in DRY_RUN mode. Similar skill: [@{}/{}], score: {}%",
                        match.getNamespaceSlug(), match.getSkillSlug(), String.format("%.2f", scorePercent));
            }
        } else {
            log.info("[SimilarityCheck] PASSED! Score {}% is below threshold {}%.",
                    String.format("%.2f", scorePercent), String.format("%.2f", thresholdPercent));
        }
    }

    @Override
    @Transactional
    public boolean saveSkillEmbedding(Long skillId, Long skillVersionId, String namespaceSlug, String skillSlug,
                                      List<PackageEntry> entries, SkillMetadata metadata) {
        if (!properties.isEnabled()) {
            return false;
        }
        try {
            String textToEmbed = buildFullInputText(entries, metadata);
            float[] vector = embeddingClient.generateEmbedding(textToEmbed);
            String vectorString = Arrays.toString(vector);

            embeddingRepository.insertOrUpdateEmbedding(
                    skillId,
                    skillVersionId,
                    namespaceSlug,
                    skillSlug,
                    properties.getOpenai().getModel(),
                    vectorString
            );
            log.info("[SimilarityCheck] Saved embedding for skill [{}/{}], versionId: {}", namespaceSlug, skillSlug, skillVersionId);
            return true;
        } catch (Exception e) {
            log.error("[SimilarityCheck] Failed to save skill embedding for skillId: {}, versionId: {}", skillId, skillVersionId, e);
            return false;
        }
    }

    @Override
    @Transactional
    public boolean saveSkillEmbeddingFromVersion(Long skillId, Long skillVersionId, String namespaceSlug, String skillSlug) {
        if (!properties.isEnabled()) {
            return false;
        }
        try {
            byte[] skillMdBytes = new byte[0];
            List<SkillFile> files = (skillFileRepository != null)
                    ? skillFileRepository.findByVersionId(skillVersionId)
                    : List.of();
            SkillFile skillMdFile = files.stream()
                    .filter(f -> "SKILL.md".equalsIgnoreCase(f.getFilePath()))
                    .findFirst()
                    .orElse(null);

            if (skillMdFile != null && storageService != null) {
                try (InputStream is = storageService.getObject(skillMdFile.getStorageKey())) {
                    skillMdBytes = is.readAllBytes();
                } catch (Exception e) {
                    log.warn("[SimilarityCheck] Could not load SKILL.md storage file for versionId: {}", skillVersionId, e);
                }
            }

            PackageEntry entry = new PackageEntry("SKILL.md", skillMdBytes, skillMdBytes.length, "text/markdown");
            SkillMetadata metadata = new SkillMetadata(
                    skillSlug,
                    "Skill version: " + skillSlug,
                    "1.0.0",
                    java.util.List.of(),
                    null,
                    java.util.Map.of()
            );

            return saveSkillEmbedding(skillId, skillVersionId, namespaceSlug, skillSlug, List.of(entry), metadata);
        } catch (Exception e) {
            log.error("[SimilarityCheck] Failed to save skill embedding from version for skillId: {}, versionId: {}", skillId, skillVersionId, e);
            return false;
        }
    }

    private String buildFullInputText(List<PackageEntry> entries, SkillMetadata metadata) {
        StringBuilder sb = new StringBuilder();
        sb.append("Title: ").append(metadata.name()).append("\n");
        if (metadata.description() != null) {
            sb.append("Description: ").append(metadata.description()).append("\n");
        }
        sb.append("\nSKILL.md Content:\n");

        entries.stream()
                .filter(e -> "SKILL.md".equalsIgnoreCase(e.path()))
                .findFirst()
                .ifPresent(e -> sb.append(new String(e.content(), StandardCharsets.UTF_8)));

        return sb.toString();
    }

    /**
     * Batch refresh and backfill vector embeddings for unvectorized published skills.
     */
    @Transactional
    public int refreshUnvectorizedSkills(int batchSize) {
        if (!properties.isEnabled()) {
            log.warn("[EmbeddingBatch] Similarity properties is disabled!");
            return 0;
        }

        String modelName = properties.getOpenai().getModel();
        log.info("[EmbeddingBatch] Querying unvectorized skills for model: {}", modelName);
        List<UnvectorizedSkillProjection> unvectorizedList = embeddingRepository.findUnvectorizedSkills(modelName, batchSize);
        log.info("[EmbeddingBatch] unvectorizedList size: {}", unvectorizedList.size());
        if (unvectorizedList.isEmpty()) {
            return 0;
        }

        log.info("[EmbeddingBatch] Found {} unvectorized published skills. Starting batch vectorization...", unvectorizedList.size());
        int successCount = 0;

        for (UnvectorizedSkillProjection projection : unvectorizedList) {
            try {
                byte[] skillMdBytes = new byte[0];
                List<SkillFile> files = (skillFileRepository != null)
                        ? skillFileRepository.findByVersionId(projection.getVersionId())
                        : List.of();
                SkillFile skillMdFile = files.stream()
                        .filter(f -> "SKILL.md".equalsIgnoreCase(f.getFilePath()))
                        .findFirst()
                        .orElse(null);

                if (skillMdFile != null && storageService != null) {
                    try (InputStream is = storageService.getObject(skillMdFile.getStorageKey())) {
                        skillMdBytes = is.readAllBytes();
                    } catch (Exception e) {
                        log.warn("[EmbeddingBatch] Could not load SKILL.md storage file for versionId: {}, falling back", projection.getVersionId());
                    }
                }

                PackageEntry entry = new PackageEntry("SKILL.md", skillMdBytes, skillMdBytes.length, "text/markdown");
                SkillMetadata metadata = new SkillMetadata(
                        projection.getSkillSlug(),
                        "Stock skill vectorized: " + projection.getSkillSlug(),
                        "1.0.0",
                        java.util.List.of(),
                        null,
                        java.util.Map.of()
                );

                boolean saved = saveSkillEmbedding(
                        projection.getSkillId(),
                        projection.getVersionId(),
                        projection.getNamespaceSlug(),
                        projection.getSkillSlug(),
                        List.of(entry),
                        metadata
                );
                if (saved) {
                    successCount++;
                }
            } catch (Exception e) {
                log.error("[EmbeddingBatch] Error vectorizing skillId: {}, versionId: {}",
                        projection.getSkillId(), projection.getVersionId(), e);
            }
        }

        log.info("[EmbeddingBatch] Batch vectorization finished. Processed {} skills successfully.", successCount);
        return successCount;
    }
}
