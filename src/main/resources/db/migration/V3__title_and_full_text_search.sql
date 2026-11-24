-- V3 (milestone 4): the page title, and full-text search over title + text.

ALTER TABLE page
    ADD COLUMN title VARCHAR(500);

-- A tsvector is PostgreSQL's pre-digested form of a text for searching: the words, reduced to
-- their stems ("running", "runs" -> "run"), with stop words ("the", "of") dropped and the position
-- of each word remembered. The database keeps this column up to date by itself (GENERATED ... STORED):
-- nothing in the application has to remember to maintain it.
--
-- Words in the title weigh more (A) than words in the body (B), so a page ABOUT "quantum" ranks
-- above one that merely mentions it once.
ALTER TABLE page
    ADD COLUMN search_vector tsvector GENERATED ALWAYS AS (
        setweight(to_tsvector('english', coalesce(title, '')), 'A') ||
        setweight(to_tsvector('english', coalesce(clean_text, '')), 'B')
    ) STORED;

-- The GIN index makes "which pages contain these words?" a lookup instead of a scan of every page.
CREATE INDEX idx_page_search ON page USING GIN (search_vector);
