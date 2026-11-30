-- Stellungnahme je Frage des Auftrags: Ergebnis aus dem Aktenprofil, Freitext und Belege (Dokument + Blatt).
-- Die Stellungnahme ist Fallinhalt. Sie hängt an der Frage und geht mit dem Auftrag, also bei Quittung, Rückzug
-- oder Fristablauf. Speichern ersetzt die Antwort (löschen und neu anlegen); das Laufzeitkonto braucht kein UPDATE.
CREATE TABLE documents.question_answer (
    process_id   uuid        NOT NULL,
    question_id  text        NOT NULL,
    finding      text        CHECK (finding ~ '^[A-Z][A-Z0-9_]{0,63}$'),
    statement    text        NOT NULL CHECK (length(statement) <= 20000),
    updated_by   text        NOT NULL,
    updated_at   timestamptz NOT NULL,
    PRIMARY KEY (process_id, question_id),
    FOREIGN KEY (process_id, question_id) REFERENCES documents.order_question ON DELETE CASCADE
);

CREATE TABLE documents.answer_evidence (
    process_id   uuid    NOT NULL,
    question_id  text    NOT NULL,
    position     integer NOT NULL CHECK (position BETWEEN 1 AND 50),
    document_id  text    NOT NULL,
    page         integer NOT NULL CHECK (page >= 1),
    PRIMARY KEY (process_id, question_id, position),
    UNIQUE (process_id, question_id, document_id, page),
    FOREIGN KEY (process_id, question_id) REFERENCES documents.question_answer ON DELETE CASCADE,
    FOREIGN KEY (process_id, document_id) REFERENCES documents.document ON DELETE CASCADE
);
