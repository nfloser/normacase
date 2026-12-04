-- Auftragsart und Vorauftrag. Die Auftragsart kommt aus dem Aktenprofil; beim Folgeauftrag nennt das Fachsystem die
-- Kennung des Vorauftrags, seinen Abschlusstag und welche der eingelieferten Dokumente schon dort vorlagen. Alles
-- gehört zum Auftrag und geht mit ihm.
ALTER TABLE documents.dossier_order
    ADD COLUMN order_type            text CHECK (order_type ~ '^[A-Z][A-Z0-9_]{0,63}$'),
    ADD COLUMN previous_reference    text CHECK (previous_reference ~ '^[A-Za-z0-9][A-Za-z0-9._/-]{0,63}$'),
    ADD COLUMN previous_completed_on date,
    ADD CHECK (previous_reference IS NOT NULL OR previous_completed_on IS NULL);

CREATE TABLE documents.previous_order_document (
    process_id   uuid NOT NULL REFERENCES documents.dossier_order ON DELETE CASCADE,
    document_id  text NOT NULL,
    PRIMARY KEY (process_id, document_id),
    FOREIGN KEY (process_id, document_id) REFERENCES documents.document ON DELETE CASCADE
);
