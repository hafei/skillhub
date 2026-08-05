package com.iflytek.skillhub.domain.skill;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "skill")
public class Skill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "namespace_id", nullable = false)
    private Long namespaceId;

    @Column(nullable = false, length = 100)
    private String slug;

    @Column(name = "display_name", length = 200)
    private String displayName;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(name = "owner_id", nullable = false)
    private String ownerId;

    /**
     * Skill author list parsed from SKILL.md frontmatter.
     * Set on first publish and immutable thereafter.
     * Empty array means the skill was created before author validation was introduced (legacy compatibility).
     *
     * <p>Stored as a PostgreSQL {@code TEXT[]} column. Hibernate 6's native array support
     * ({@code @JdbcTypeCode(SqlTypes.ARRAY)}) is used instead of an {@code AttributeConverter}
     * to avoid the {@code BasicPluralType} ClassCastException that occurs when wrapping
     * array types in a converter.
     */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "authors", columnDefinition = "TEXT[]")
    private String[] authors = new String[0];

    @Column(name = "source_skill_id")
    private Long sourceSkillId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SkillVisibility visibility;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SkillStatus status;

    @Column(name = "latest_version_id")
    private Long latestVersionId;

    @Column(name = "download_count", nullable = false)
    private Long downloadCount = 0L;

    @Column(nullable = false)
    private boolean hidden = false;

    @Column(name = "hidden_at")
    private Instant hiddenAt;

    @Column(name = "hidden_by", length = 128)
    private String hiddenBy;

    @Column(name = "star_count", nullable = false)
    private Integer starCount = 0;

    @Column(name = "subscription_count", nullable = false)
    private Integer subscriptionCount = 0;

    @Column(name = "rating_avg", precision = 3, scale = 2, nullable = false)
    private BigDecimal ratingAvg = BigDecimal.ZERO;

    @Column(name = "rating_count", nullable = false)
    private Integer ratingCount = 0;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_by")
    private String updatedBy;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Skill() {
    }

    public Skill(Long namespaceId, String slug, String ownerId, SkillVisibility visibility) {
        this.namespaceId = namespaceId;
        this.slug = slug;
        this.ownerId = ownerId;
        this.visibility = visibility;
        this.status = SkillStatus.ACTIVE;
        this.authors = new String[0];
    }

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now(Clock.systemUTC());
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now(Clock.systemUTC());
    }

    // Getters
    public Long getId() {
        return id;
    }

    public Long getNamespaceId() {
        return namespaceId;
    }

    public String getSlug() {
        return slug;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getSummary() {
        return summary;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public Long getSourceSkillId() {
        return sourceSkillId;
    }

    public SkillVisibility getVisibility() {
        return visibility;
    }

    public SkillStatus getStatus() {
        return status;
    }

    public Long getLatestVersionId() {
        return latestVersionId;
    }

    public Long getDownloadCount() {
        return downloadCount;
    }

    public boolean isHidden() {
        return hidden;
    }

    public Instant getHiddenAt() {
        return hiddenAt;
    }

    public String getHiddenBy() {
        return hiddenBy;
    }

    public Integer getStarCount() {
        return starCount;
    }

    public Integer getSubscriptionCount() {
        return subscriptionCount;
    }

    public BigDecimal getRatingAvg() {
        return ratingAvg;
    }

    public Integer getRatingCount() {
        return ratingCount;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<String> getAuthors() {
        return authors != null && authors.length > 0 ? Arrays.asList(authors) : List.of();
    }

    /**
     * Returns {@code true} if no authors have been set yet (legacy compatibility mode).
     * When {@code true}, the next publish may bind the author list without conflict checking.
     */
    public boolean isAuthorsUnset() {
        return authors == null || authors.length == 0;
    }

    /**
     * Returns {@code true} if the incoming author list matches the stored author list,
     * treating order-insensitively. Legacy skills (empty authors) always match.
     */
    public boolean authorsMatch(List<String> incoming) {
        if (isAuthorsUnset()) {
            // Legacy skill: accept any author list on next publish
            return true;
        }
        if (incoming == null || incoming.isEmpty()) {
            return false;
        }
        Set<String> stored = new HashSet<>(Arrays.asList(this.authors));
        Set<String> provided = new HashSet<>(incoming);
        return stored.equals(provided);
    }

    // Setters
    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public void setSourceSkillId(Long sourceSkillId) {
        this.sourceSkillId = sourceSkillId;
    }

    public void setVisibility(SkillVisibility visibility) {
        this.visibility = visibility;
    }

    public void setStatus(SkillStatus status) {
        this.status = status;
    }

    public void setLatestVersionId(Long latestVersionId) {
        this.latestVersionId = latestVersionId;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    public void setHiddenAt(Instant hiddenAt) {
        this.hiddenAt = hiddenAt;
    }

    public void setHiddenBy(String hiddenBy) {
        this.hiddenBy = hiddenBy;
    }

    public void setAuthors(List<String> authors) {
        this.authors = authors != null ? authors.toArray(new String[0]) : new String[0];
    }
}
