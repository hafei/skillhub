-- V46__skill_add_authors.sql
-- Add authors array column to skill table.
-- authors stores the SKILL.md 'author' frontmatter field, normalized to a
-- list of strings. Empty array ({}) indicates a legacy skill without an
-- author declared at publish time.

ALTER TABLE skill
    ADD COLUMN IF NOT EXISTS authors TEXT[] NOT NULL DEFAULT '{}';

-- GIN index enables efficient array-containment queries (e.g. authors @> ARRAY['Alice'])
CREATE INDEX IF NOT EXISTS idx_skill_authors
    ON skill USING GIN (authors);

COMMENT ON COLUMN skill.authors IS
    'Skill author list parsed from SKILL.md frontmatter. Set on first publish and immutable thereafter. '
    'Empty array means the skill was created before this column existed (legacy compatibility).';
