-- Prüfumfang je Frage: nach welchen Bereichen der Kodierung die Frage fragt. Leer heißt nicht eingeschränkt. Gehört
-- zur Frage und geht mit dem Auftrag.
ALTER TABLE documents.order_question
    ADD COLUMN coding_scope text[] NOT NULL DEFAULT '{}'
        CHECK (coding_scope <@ ARRAY['MAIN_DIAGNOSIS', 'SECONDARY_DIAGNOSIS', 'PROCEDURE']::text[]);
