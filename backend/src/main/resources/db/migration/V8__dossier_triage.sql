-- Aktensichtung. Je Dokument die Dokumentklasse (KDL-Code) und der Eingangszeitpunkt; dazu der Auftrag des Vorgangs:
-- Aktenprofil, Bezugszeitraum, Fragen mit Prüfgegenstand und angeforderte Unterlagen. Alles gehört zum Vorgang und
-- wird mit ihm gelöscht.
ALTER TABLE documents.document
    ADD COLUMN document_class text CHECK (document_class ~ '^[A-Z]{2}[0-9]{6}$'),
    ADD COLUMN received_at    timestamptz;

CREATE TABLE documents.dossier_order (
    process_id   uuid PRIMARY KEY,
    profile_id   text NOT NULL CHECK (profile_id ~ '^[a-z0-9][a-z0-9.-]{0,63}$'),
    period_from  date,
    period_to    date,
    CHECK (period_from IS NULL OR period_to IS NULL OR period_from <= period_to)
);

CREATE TABLE documents.order_question (
    process_id   uuid    NOT NULL REFERENCES documents.dossier_order ON DELETE CASCADE,
    question_id  text    NOT NULL,
    position     integer NOT NULL,
    topic        text    NOT NULL CHECK (topic ~ '^[A-Z][A-Z0-9_]{0,63}$'),
    text         text    NOT NULL,
    PRIMARY KEY (process_id, question_id)
);

CREATE TABLE documents.requested_document (
    process_id      uuid NOT NULL REFERENCES documents.dossier_order ON DELETE CASCADE,
    document_class  text NOT NULL CHECK (document_class ~ '^[A-Z]{2}[0-9]{6}$'),
    requested_on    date,
    due_on          date,
    PRIMARY KEY (process_id, document_class)
);
