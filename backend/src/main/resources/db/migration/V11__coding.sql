-- Kodiervergleich. Die Kodierung des Krankenhauses kommt mit dem Auftrag, die Änderungen des Gutachters (Ersetzen,
-- Hinzufügen, Streichen) entstehen in der Bearbeitung. Beides ist Fallinhalt und geht mit dem Auftrag. Gespeichert
-- wird nur, was übermittelt oder eingegeben wurde; Gruppierungsergebnisse werden bei jedem Abruf neu berechnet.
CREATE TABLE documents.hospital_coding (
    process_id      uuid PRIMARY KEY REFERENCES documents.dossier_order ON DELETE CASCADE,
    billed_drg      text CHECK (billed_drg ~ '^[A-Z0-9][A-Z0-9-]{2,9}$'),
    main_diagnosis  text NOT NULL CHECK (main_diagnosis ~ '^[A-Z][0-9]{2}(\.[0-9]{1,2})?$')
);

CREATE TABLE documents.hospital_code (
    process_id  uuid    NOT NULL REFERENCES documents.hospital_coding ON DELETE CASCADE,
    target      text    NOT NULL CHECK (target IN ('SECONDARY_DIAGNOSIS', 'PROCEDURE')),
    position    integer NOT NULL CHECK (position BETWEEN 1 AND 100),
    code        text    NOT NULL,
    PRIMARY KEY (process_id, target, position),
    UNIQUE (process_id, target, code)
);

CREATE TABLE documents.coding_change (
    process_id  uuid        NOT NULL REFERENCES documents.hospital_coding ON DELETE CASCADE,
    position    integer     NOT NULL CHECK (position BETWEEN 1 AND 100),
    kind        text        NOT NULL CHECK (kind IN ('REPLACE', 'ADD', 'REMOVE')),
    target      text        NOT NULL CHECK (target IN ('MAIN_DIAGNOSIS', 'SECONDARY_DIAGNOSIS', 'PROCEDURE')),
    from_code   text,
    to_code     text,
    updated_by  text        NOT NULL,
    updated_at  timestamptz NOT NULL,
    PRIMARY KEY (process_id, position),
    CHECK ((kind = 'ADD') = (from_code IS NULL)),
    CHECK ((kind = 'REMOVE') = (to_code IS NULL))
);
