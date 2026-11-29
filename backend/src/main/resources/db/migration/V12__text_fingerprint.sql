-- Fingerabdruck des Seitentexts (MinHash, 64 Werte à 8 Byte) je Dokument, um fast gleiche Dokumente in der
-- Aktensichtung zu nennen. Abgeleitet aus dem Text, ohne ihn wiederherstellen zu können; geht mit dem Dokument.
-- Null ohne genug Text.
ALTER TABLE documents.document ADD COLUMN text_fingerprint bytea CHECK (text_fingerprint IS NULL OR length(text_fingerprint) = 512);
