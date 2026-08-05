-- V47__skill_restore_namespace_slug_uniqueness.sql
-- V13 replaced UNIQUE(namespace_id, slug) with UNIQUE(namespace_id, slug, owner_id)
-- to support owner-isolated skill records with the same name in the same namespace.
--
-- With the introduction of the author-based identity model (V46), a skill is now
-- uniquely identified by (namespace_id, slug). Two different owners may only hold
-- the same slug if they are the same logical skill (same author list). This
-- migration restores the tighter UNIQUE(namespace_id, slug) constraint and drops
-- the owner-partitioned one.
--
-- PRECONDITION: there must be no duplicate (namespace_id, slug) rows that have
-- different owner_ids. Run the data-quality check below before applying:
--   SELECT namespace_id, slug, COUNT(*) FROM skill GROUP BY namespace_id, slug HAVING COUNT(*) > 1;

ALTER TABLE skill
    DROP CONSTRAINT IF EXISTS skill_namespace_id_slug_owner_id_key;

ALTER TABLE skill
    ADD CONSTRAINT skill_namespace_id_slug_key UNIQUE (namespace_id, slug);
