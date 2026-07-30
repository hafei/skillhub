package com.iflytek.skillhub.controller.portal;

import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.controller.BaseApiController;
import com.iflytek.skillhub.controller.support.SkillPackageArchiveExtractor;
import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.skill.service.SkillPublishService;
import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.dto.PublishResponse;
import com.iflytek.skillhub.metrics.SkillHubMetrics;
import com.iflytek.skillhub.ratelimit.RateLimit;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Upload endpoints for skill packages.
 *
 * <p>The controller is responsible for archive extraction and request shaping,
 * while the domain service owns all publication validation and state changes.
 */
@RestController
@RequestMapping({"/api/v1/skills", "/api/web/skills"})
public class SkillPublishController extends BaseApiController {

    private final SkillPublishService skillPublishService;
    private final SkillPackageArchiveExtractor skillPackageArchiveExtractor;
    private final SkillHubMetrics skillHubMetrics;

    public SkillPublishController(SkillPublishService skillPublishService,
                                  SkillPackageArchiveExtractor skillPackageArchiveExtractor,
                                  ApiResponseFactory responseFactory,
                                  SkillHubMetrics skillHubMetrics) {
        super(responseFactory);
        this.skillPublishService = skillPublishService;
        this.skillPackageArchiveExtractor = skillPackageArchiveExtractor;
        this.skillHubMetrics = skillHubMetrics;
    }

    /**
     * Publishes an uploaded package into the target namespace after archive
     * extraction and visibility parsing.
     */
    private static final Set<String> DUPLICATE_SKILL_ERROR_CODES = Set.of(
            "error.skill.version.exists",
            "error.skill.publish.nameConflict",
            "error.skill.publish.nameConflict.private",
            "error.skill.publish.archived"
    );

    @PostMapping("/{namespace}/publish")
    @RateLimit(category = "publish", authenticated = 10, anonymous = 0)
    public ApiResponse<PublishResponse> publish(
            @PathVariable String namespace,
            @RequestParam("file") MultipartFile file,
            @RequestParam("visibility") String visibility,
            @RequestParam(value = "confirmWarnings", defaultValue = "false") boolean confirmWarnings,
            @AuthenticationPrincipal PlatformPrincipal principal) throws IOException {

        SkillVisibility skillVisibility = SkillVisibility.valueOf(visibility.toUpperCase());

        List<SkillPackageArchiveExtractor.ExtractionResult> extractionResults;
        try {
            extractionResults = skillPackageArchiveExtractor.extractMultipleSkillsWithWarnings(file);
        } catch (IllegalArgumentException e) {
            throw new DomainBadRequestException("error.skill.publish.package.invalid", e.getMessage());
        }

        if (extractionResults.isEmpty()) {
            throw new DomainBadRequestException("error.skill.publish.package.invalid", "No valid skills found in package");
        }

        if (!confirmWarnings) {
            List<String> allWarnings = extractionResults.stream()
                    .flatMap(r -> r.warnings().stream())
                    .toList();
            if (!allWarnings.isEmpty()) {
                throw new DomainBadRequestException(
                        "error.skill.publish.precheck.confirmRequired",
                        String.join("\n", allWarnings));
            }
        }

        List<PublishResponse> publishedResponses = new ArrayList<>();
        DomainBadRequestException lastDuplicateException = null;

        for (SkillPackageArchiveExtractor.ExtractionResult result : extractionResults) {
            try {
                SkillPublishService.PublishResult publishResult = skillPublishService.publishFromEntries(
                        namespace,
                        result.entries(),
                        principal.userId(),
                        skillVisibility,
                        principal.platformRoles(),
                        confirmWarnings
                );

                PublishResponse response = new PublishResponse(
                        publishResult.skillId(),
                        namespace,
                        publishResult.slug(),
                        publishResult.version().getVersion(),
                        publishResult.version().getStatus().name(),
                        publishResult.version().getFileCount(),
                        publishResult.version().getTotalSize()
                );
                skillHubMetrics.incrementSkillPublish(namespace, publishResult.version().getStatus().name());
                publishedResponses.add(response);
            } catch (DomainBadRequestException e) {
                if (DUPLICATE_SKILL_ERROR_CODES.contains(e.messageCode())) {
                    lastDuplicateException = e;
                    continue;
                }
                throw e;
            }
        }

        if (publishedResponses.isEmpty()) {
            if (lastDuplicateException != null) {
                throw lastDuplicateException;
            }
            throw new DomainBadRequestException("error.skill.publish.package.invalid", "No valid skills found in package");
        }

        PublishResponse finalResponse;
        if (publishedResponses.size() == 1 && extractionResults.size() == 1) {
            finalResponse = publishedResponses.get(0);
        } else {
            PublishResponse first = publishedResponses.get(0);
            finalResponse = new PublishResponse(
                    first.skillId(),
                    namespace,
                    "batch-upload (" + publishedResponses.size() + " skills)",
                    first.version(),
                    first.status(),
                    publishedResponses.stream().mapToInt(PublishResponse::fileCount).sum(),
                    publishedResponses.stream().mapToLong(PublishResponse::totalSize).sum(),
                    publishedResponses
            );
        }

        return ok("response.success.published", finalResponse);
    }
}
