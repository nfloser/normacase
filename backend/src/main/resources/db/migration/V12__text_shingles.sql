-- Wort-Dreiergruppen des Seitentexts je Dokument als 32-Bit-Werte (höchstens 4.096), um fast gleiche Dokumente in der
-- Aktensichtung zu nennen. Abgeleitet aus dem Text, ohne ihn wiederherstellen zu können; geht mit dem Dokument.
-- Null ohne genug Text.
ALTER TABLE documents.document ADD COLUMN text_shingles bytea
    CHECK (text_shingles IS NULL OR (length(text_shingles) BETWEEN 4 AND 16384 AND length(text_shingles) % 4 = 0));
