-- Text je Seite für die Volltextsuche in der Akte. Fallinhalt: wird mit dem Dokument gelöscht (Zero Retention).
CREATE TABLE documents.page_text (
    process_id  uuid    NOT NULL,
    document_id text    NOT NULL,
    page        integer NOT NULL CHECK (page >= 1),
    body        text    NOT NULL,
    tsv         tsvector GENERATED ALWAYS AS (to_tsvector('german', body)) STORED,
    PRIMARY KEY (process_id, document_id, page),
    FOREIGN KEY (process_id, document_id) REFERENCES documents.document ON DELETE CASCADE
);

CREATE INDEX page_text_tsv ON documents.page_text USING gin (tsv);
