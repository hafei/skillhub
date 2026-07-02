package com.iflytek.skillhub.repository;

import com.iflytek.skillhub.domain.label.LabelDefinition;
import com.iflytek.skillhub.domain.label.LabelDefinitionService;
import com.iflytek.skillhub.domain.label.LabelTranslation;
import com.iflytek.skillhub.domain.label.SkillLabel;
import com.iflytek.skillhub.domain.label.SkillLabelRepository;
import com.iflytek.skillhub.domain.namespace.Namespace;
import com.iflytek.skillhub.domain.namespace.NamespaceRepository;
import com.iflytek.skillhub.domain.namespace.NamespaceStatus;
import com.iflytek.skillhub.domain.namespace.NamespaceType;
import com.iflytek.skillhub.domain.review.PromotionRequestRepository;
import com.iflytek.skillhub.domain.review.ReviewTaskStatus;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillStatus;
import com.iflytek.skillhub.domain.skill.service.SkillLifecycleProjectionService;
import com.iflytek.skillhub.dto.SkillLabelDto;
import com.iflytek.skillhub.dto.SkillLifecycleVersionResponse;
import com.iflytek.skillhub.dto.SkillSummaryResponse;
import com.iflytek.skillhub.service.LabelLocalizationService;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;

@Repository
public class JpaMySkillQueryRepository implements MySkillQueryRepository {

    private final NamespaceRepository namespaceRepository;
    private final PromotionRequestRepository promotionRequestRepository;
    private final SkillLifecycleProjectionService skillLifecycleProjectionService;
    private final SkillLabelRepository skillLabelRepository;
    private final LabelDefinitionService labelDefinitionService;
    private final LabelLocalizationService labelLocalizationService;

    public JpaMySkillQueryRepository(NamespaceRepository namespaceRepository,
                                     PromotionRequestRepository promotionRequestRepository,
                                     SkillLifecycleProjectionService skillLifecycleProjectionService,
                                     SkillLabelRepository skillLabelRepository,
                                     LabelDefinitionService labelDefinitionService,
                                     LabelLocalizationService labelLocalizationService) {
        this.namespaceRepository = namespaceRepository;
        this.promotionRequestRepository = promotionRequestRepository;
        this.skillLifecycleProjectionService = skillLifecycleProjectionService;
        this.skillLabelRepository = skillLabelRepository;
        this.labelDefinitionService = labelDefinitionService;
        this.labelLocalizationService = labelLocalizationService;
    }

    @Override
    public List<SkillSummaryResponse> getSkillSummaries(List<Skill> skills, String currentUserId) {
        return getSkillSummaries(skills, currentUserId, null);
    }

    @Override
    public List<SkillSummaryResponse> getSkillSummaries(List<Skill> skills, String currentUserId, String lang) {
        if (skills.isEmpty()) {
            return List.of();
        }
        Map<Long, Namespace> namespacesById = namespaceRepository.findByIdIn(
                        skills.stream().map(Skill::getNamespaceId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(Namespace::getId, Function.identity()));

        List<Long> skillIds = skills.stream().map(Skill::getId).toList();
        Map<Long, List<SkillLabelDto>> labelsBySkillId = fetchLabelsForSkills(skillIds, lang);

        return skills.stream()
                .map(skill -> toSummaryResponse(
                        skill,
                        currentUserId,
                        namespacesById,
                        labelsBySkillId.getOrDefault(skill.getId(), List.of())
                ))
                .toList();
    }

    private Map<Long, List<SkillLabelDto>> fetchLabelsForSkills(List<Long> skillIds, String lang) {
        if (skillIds.isEmpty()) {
            return Map.of();
        }
        List<SkillLabel> skillLabels = skillLabelRepository.findBySkillIdIn(skillIds);
        List<Long> labelIds = skillLabels.stream()
                .map(SkillLabel::getLabelId)
                .distinct()
                .toList();
        Map<Long, LabelDefinition> definitionsById = labelIds.isEmpty()
                ? Map.of()
                : labelDefinitionService.listByIds(labelIds).stream()
                .collect(Collectors.toMap(LabelDefinition::getId, Function.identity()));
        Map<Long, List<LabelTranslation>> translationsByLabelId = labelIds.isEmpty()
                ? Map.of()
                : labelDefinitionService.listTranslationsByLabelIds(labelIds);

        Map<Long, List<SkillLabelDto>> labelsBySkillId = skillLabels.stream()
                .filter(sl -> definitionsById.containsKey(sl.getLabelId()))
                .collect(Collectors.groupingBy(
                        SkillLabel::getSkillId,
                        Collectors.mapping(sl -> {
                            LabelDefinition def = definitionsById.get(sl.getLabelId());
                            String displayName = labelLocalizationService.resolveDisplayName(
                                    def.getSlug(),
                                    translationsByLabelId.getOrDefault(def.getId(), List.of()),
                                    lang
                            );
                            return new SkillLabelDto(def.getSlug(), def.getType().name(), displayName);
                        }, Collectors.toList())
                ));

        labelsBySkillId.replaceAll((k, list) -> list.stream()
                .sorted(java.util.Comparator.comparing(SkillLabelDto::type).thenComparing(SkillLabelDto::slug))
                .toList());

        return labelsBySkillId;
    }

    private SkillSummaryResponse toSummaryResponse(Skill skill,
                                                   String currentUserId,
                                                   Map<Long, Namespace> namespacesById,
                                                   List<SkillLabelDto> labels) {
        Namespace namespace = namespacesById.get(skill.getNamespaceId());
        SkillLifecycleProjectionService.Projection projection = skillLifecycleProjectionService.projectForViewer(
                skill,
                currentUserId,
                Map.of()
        );
        if (skill.getOwnerId().equals(currentUserId)) {
            projection = skillLifecycleProjectionService.projectForOwnerSummary(skill);
        }
        SkillLifecycleProjectionService.VersionProjection headlineVersion = projection.headlineVersion();
        SkillLifecycleProjectionService.VersionProjection publishedVersion = projection.publishedVersion();
        SkillLifecycleProjectionService.VersionProjection ownerPreviewVersion = projection.ownerPreviewVersion();

        return new SkillSummaryResponse(
                skill.getId(),
                skill.getSlug(),
                skill.getDisplayName(),
                skill.getSummary(),
                skill.getVisibility().name(),
                skill.getStatus().name(),
                skill.getDownloadCount(),
                skill.getStarCount(),
                skill.getRatingAvg(),
                skill.getRatingCount(),
                namespace != null ? namespace.getSlug() : null,
                skill.getUpdatedAt(),
                canSubmitPromotion(skill, publishedVersion, namespace),
                toLifecycleVersion(headlineVersion),
                toLifecycleVersion(publishedVersion),
                toLifecycleVersion(ownerPreviewVersion),
                projection.resolutionMode().name(),
                labels
        );
    }

    private boolean canSubmitPromotion(Skill skill,
                                       SkillLifecycleProjectionService.VersionProjection publishedVersion,
                                       Namespace namespace) {
        if (namespace == null) {
            return false;
        }
        if (namespace.getType() == NamespaceType.GLOBAL) {
            return false;
        }
        if (namespace.getStatus() != NamespaceStatus.ACTIVE || skill.getStatus() != SkillStatus.ACTIVE) {
            return false;
        }
        if (promotionRequestRepository.findBySourceSkillIdAndStatus(skill.getId(), ReviewTaskStatus.PENDING).isPresent()) {
            return false;
        }
        if (promotionRequestRepository.findBySourceSkillIdAndStatus(skill.getId(), ReviewTaskStatus.APPROVED).isPresent()) {
            return false;
        }
        return publishedVersion != null && "PUBLISHED".equals(publishedVersion.status());
    }

    private SkillLifecycleVersionResponse toLifecycleVersion(SkillLifecycleProjectionService.VersionProjection projection) {
        if (projection == null) {
            return null;
        }
        return new SkillLifecycleVersionResponse(projection.id(), projection.version(), projection.status());
    }
}
