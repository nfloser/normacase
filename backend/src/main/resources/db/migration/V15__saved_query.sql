-- Gespeicherte Abfragen der Prüfwerkstatt je Konto, optional für eine Rolle geteilt. Inhalt ist nur die Ansicht
-- (Arbeitsliste, Spalten, Sortierung, Filter, Bedingungen), keine Fallinhalte; Bedingungen auf Namensfelder werden
-- beim Speichern abgelehnt. Gelöscht von der anlegenden Person; die Kennung ist der Anmeldename.
-- V15, weil V13 und V14 für den Prüfumfang und den Folgeauftrag vorgesehen sind (#478, #479).
CREATE TABLE workflow.saved_query (
    query_id     uuid PRIMARY KEY,
    owner        text        NOT NULL,
    name         text        NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    shared_with  text        CHECK (shared_with IN ('gutachter', 'freigabe')),
    definition   jsonb       NOT NULL,
    created_at   timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL,
    UNIQUE (owner, name)
);
CREATE INDEX saved_query_shared_idx ON workflow.saved_query (shared_with) WHERE shared_with IS NOT NULL;
