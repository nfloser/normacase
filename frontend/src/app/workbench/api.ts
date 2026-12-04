import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, shareReplay } from 'rxjs';
import { isObject, parseExact } from '../shared/json';

export interface QueueCount { readonly id: string; readonly count: number }

export interface ProcessSummary {
  readonly processId: string;
  readonly externalReference: { system: string; caseId: string };
  readonly knowledgeRelease: string | null;
  readonly state: string;
  readonly outcome: string;
  readonly receivedAt: string;
  readonly expiresAt: string;
  readonly displayName: string | null;
  readonly confirmedBy: string | null;
  readonly documentCount: number;
  readonly missingFieldCount: number;
  /** Aktenprofil des Auftrags, falls einer mitgeliefert wurde. */
  readonly dossierProfile?: string | null;
  /** Auftragsart mit Bezeichnung aus dem Aktenprofil; fehlt bei älteren Servern. */
  readonly orderType?: { readonly id: string; readonly label: string } | null;
  /** Arbeitsliste, aus der der Vorgang geladen wurde (von der Oberfläche gesetzt). */
  readonly queue?: string;
}

export interface DossierSearch {
  readonly searchableDocuments: number;
  readonly matchedDocuments: number;
  readonly markStart: string;
  readonly markEnd: string;
  readonly hits: readonly { documentId: string; page: number; snippet: string }[];
}

export interface DossierProfileSummary {
  readonly id: string;
  readonly releaseId: string;
  readonly label: string;
  readonly validationLevel: string;
  readonly reviewState: string;
}

export interface DocumentMeta {
  readonly id: string;
  readonly title: string;
  readonly mediaType: string;
  readonly sha256: string;
  readonly sizeBytes: number;
  readonly pageCount: number;
  /** Dokumentart laut Fachsystem: ORDER, MEDICAL, CARE, PROOF oder OTHER. */
  readonly category?: string;
  readonly issuedOn?: string | null;
  /** Angaben der Falleingabe, die laut Fachsystem aus diesem Dokument stammen (Feld und Seite). */
  readonly references?: readonly DocumentReference[];
  /** Dokumentklasse als KDL-Code, z. B. AD010103. */
  readonly documentClass?: string | null;
  readonly receivedAt?: string | null;
}

/** Aktensichtung: Akte nach dem Auftrag geordnet (GET /api/v1/processes/{id}/dossier). */
export interface Dossier {
  readonly profile: {
    readonly id: string; readonly releaseId: string; readonly label: string;
    readonly validationLevel: string; readonly reviewState: string;
    readonly documentClasses: Record<string, string>; readonly topics: Record<string, string>;
  } | null;
  readonly order: {
    /** Auftragsart aus dem Aktenprofil; fehlt bei älteren Servern. */
    readonly orderType?: { readonly id: string; readonly label: string; readonly followUp: boolean } | null;
    /** Vorauftrag eines Folgeauftrags. */
    readonly previousOrder?: { readonly reference: string; readonly completedOn: string | null; readonly documentCount: number } | null;
    readonly periodFrom: string | null; readonly periodTo: string | null;
    readonly questions: readonly DossierQuestion[];
    readonly requestedDocuments: readonly DossierRequest[];
  } | null;
  readonly counts: Record<string, number>;
  /** Zahl der Dokumente mit fast gleichem Text wie ein früheres; fehlt bei älteren Servern. */
  readonly similarCount?: number;
  readonly entries: readonly DossierEntry[];
}
export interface DossierQuestion {
  readonly id: string; readonly topic: string; readonly text: string;
  /** Prüfumfang der Kodierung; leer heißt nicht eingeschränkt. Fehlt bei älteren Servern. */
  readonly codingScope?: readonly CodingTarget[];
  readonly documentClasses: readonly string[]; readonly missingClasses: readonly string[];
}
export interface DossierRequest {
  readonly documentClass: string; readonly requestedOn: string | null; readonly dueOn: string | null;
  readonly state: 'RECEIVED' | 'LATE' | 'MISSING'; readonly documentId: string | null; readonly receivedOn: string | null;
}
export interface DossierEntry {
  readonly documentId: string;
  readonly level: 'QUESTION' | 'CASE' | 'OUTSIDE_PERIOD' | 'UNASSIGNED' | 'DUPLICATE';
  readonly reasons: readonly { kind: string; value: string | null }[];
  readonly duplicateOf: string | null;
  /** Früheres Dokument mit fast gleichem Text; die Stufe bleibt davon unberührt. */
  readonly similarTo?: string | null;
}

export interface DocumentReference { readonly field: string; readonly page: number }

export interface HistoryEntry { readonly at: string; readonly actor: string; readonly action: string; readonly reason: string | null }

/** Fallakte. {@code assessment} und {@code caseInput} sind exakt geparst (Zahlen als ExactNumber). */
export interface ProcessDetail {
  readonly processId: string;
  readonly externalReference: { system: string; caseId: string };
  readonly displayName: string | null;
  readonly knowledgeRelease: string | null;
  readonly state: string;
  readonly queue: string;
  readonly technicalError?: string | null;
  readonly outcome: string;
  readonly evidenceId: string | null;
  readonly confirmedBy: string | null;
  readonly receivedAt: string;
  readonly expiresAt: string;
  readonly assessment: unknown;
  readonly caseInput: unknown;
  readonly documents: DocumentMeta[];
  readonly history: HistoryEntry[];
  readonly actions: string[];
  /** Vorgang hat einen Auftrag zur Akte; dann gibt es eine Stellungnahme je Frage. */
  readonly hasOrder?: boolean;
}

export interface StatementEvidence { readonly documentId: string; readonly page: number }
export interface StatementAnswer {
  readonly finding: string | null;
  readonly statement: string;
  readonly evidence: StatementEvidence[];
  readonly updatedBy: string;
  readonly updatedAt: string;
}
export interface StatementIssue {
  readonly questionId: string | null;
  readonly code: string;
  readonly severity: 'BLOCKING' | 'HINT';
  readonly field: 'FINDING' | 'STATEMENT' | 'EVIDENCE' | null;
  readonly values: string[];
}
export interface StatementFinding {
  readonly id: string;
  readonly label: string;
  readonly requiresEvidence: boolean;
  readonly onlyWhenDocumentsMissing: boolean;
}
/** Stellungnahme je Frage mit Vollständigkeit (GET /api/v1/processes/{id}/statement). */
export interface Statement {
  readonly editable: boolean;
  readonly complete: boolean;
  readonly blocking: number;
  readonly profileReviewState: string | null;
  readonly documentClasses: Record<string, string>;
  readonly topics: Record<string, string>;
  readonly findings: StatementFinding[];
  readonly questions: { id: string; topic: string; text: string; codingScope?: CodingTarget[]; missingClasses: string[]; answer: StatementAnswer | null }[];
  readonly issues: StatementIssue[];
}
export type CodingKind = 'REPLACE' | 'ADD' | 'REMOVE';
export type CodingTarget = 'MAIN_DIAGNOSIS' | 'SECONDARY_DIAGNOSIS' | 'PROCEDURE';
export interface CodingChange { readonly kind: CodingKind; readonly target: CodingTarget; readonly fromCode: string | null; readonly toCode: string | null }
export interface Grouping {
  readonly status: 'GROUPED' | 'UNKNOWN' | 'UNAVAILABLE';
  readonly drg: string | null;
  readonly label: string | null;
  /** Dezimaltext mit Punkt, exakt wie vom Server. */
  readonly relativeWeight: string | null;
  readonly amount: string | null;
}
export interface Coding {
  readonly mainDiagnosis: string;
  readonly secondaryDiagnoses: string[];
  readonly procedures: string[];
  readonly billedDrg?: string | null;
  readonly grouping: Grouping;
}
/** Kodiervergleich (GET /api/v1/processes/{id}/coding). */
export interface CodingComparison {
  readonly editable: boolean;
  readonly grouper: { available: boolean; id: string | null; releaseId: string | null; label: string | null; validationLevel: string | null; currency: string | null };
  readonly hospital: Coding;
  readonly assessor: Coding;
  readonly changes: CodingChange[];
  /** Prüfumfang: je Bereich die Fragen, die ihn beauftragen; leer heißt nicht beauftragt. Fehlt bei älteren Servern. */
  readonly scope?: Partial<Record<CodingTarget, string[]>>;
  /** Geänderte Bereiche ohne Frage dazu. */
  readonly outsideScope?: CodingTarget[];
  readonly impact: { drgChanged: boolean; relativeWeightDelta: string; amountDelta: string } | null;
}
export interface AnswerRequest { finding: string | null; statement: string; evidence: StatementEvidence[] }

export interface Labels { readonly label: string; readonly helpText?: string }
export interface PresentationExample { readonly id: string; readonly label: string; readonly caseFile?: string }
export interface Presentation {
  readonly name?: string;
  readonly description?: string;
  readonly examples?: PresentationExample[];
  readonly fields?: Record<string, Labels>;
  readonly evidenceRequirements?: Record<string, Labels>;
  readonly outputs?: Record<string, { label: string; choices: Record<string, string> }>;
}

export interface ReleaseSummary {
  readonly releaseId: string;
  readonly validationLevel?: string;
  readonly fields: { id: string; type: 'truth' | 'number'; required: boolean }[];
  readonly evidenceRequirements: string[];
}

export interface BatchResult { readonly processId: string; readonly result: string }

/** Meine Ablage: eigene Ordner, Markierungen je Vorgang und Arbeitslistenfarben des angemeldeten Kontos. */
export interface Folder { readonly id: string; readonly parentId: string | null; readonly label: string; readonly color: string }
export interface Mark {
  readonly processId: string;
  readonly folderId: string | null;
  readonly color: string | null;
  readonly bookmark: boolean;
  readonly note: string | null;
}
export interface Workspace {
  readonly folders: Folder[];
  readonly marks: Mark[];
  readonly queueColors: Record<string, string>;
}
export type MarkCommand =
  | { command: 'MOVE'; folderId: string | null }
  | { command: 'COLOR'; color: string | null }
  | { command: 'BOOKMARK'; bookmark: boolean }
  | { command: 'NOTE'; note: string | null };
export interface FolderRequest { readonly label: string; readonly color: string; readonly parentId: string | null }

@Injectable({ providedIn: 'root' })
export class WorkbenchApi {
  private readonly http = inject(HttpClient);
  private readonly presentations = new Map<string, Observable<Presentation>>();
  private releasesCache?: Observable<ReleaseSummary[]>;
  private profilesCache?: Observable<DossierProfileSummary[]>;

  queues(): Observable<QueueCount[]> {
    return this.http.get<QueueCount[]>('/api/v1/queues');
  }

  processes(queue: string): Observable<ProcessSummary[]> {
    return this.http.get<ProcessSummary[]>('/api/v1/processes', { params: { queue } });
  }

  process(id: string): Observable<ProcessDetail> {
    return this.http.get(`/api/v1/processes/${encodeURIComponent(id)}`, { responseType: 'text' }).pipe(
      map((text) => {
        const parsed = parseExact(text);
        if (!isObject(parsed)) throw new Error('Ungültige Fallakte');
        const plain = JSON.parse(text) as ProcessDetail;
        return { ...plain, assessment: parsed['assessment'], caseInput: parsed['caseInput'] };
      }),
    );
  }

  dossierSearch(id: string, query: string): Observable<DossierSearch> {
    return this.http.get<DossierSearch>(`/api/v1/processes/${encodeURIComponent(id)}/dossier/search`, { params: { q: query } });
  }

  dossier(id: string): Observable<Dossier> {
    return this.http.get<Dossier>(`/api/v1/processes/${encodeURIComponent(id)}/dossier`);
  }

  presentation(releaseId: string): Observable<Presentation> {
    let cached = this.presentations.get(releaseId);
    if (!cached) {
      cached = this.http
        .get<Presentation>(`/api/v1/knowledge/releases/${encodeURIComponent(releaseId)}/presentation`)
        .pipe(shareReplay(1));
      this.presentations.set(releaseId, cached);
    }
    return cached;
  }

  dossierProfiles(): Observable<DossierProfileSummary[]> {
    this.profilesCache ??= this.http.get<DossierProfileSummary[]>('/api/v1/knowledge/dossier-profiles').pipe(shareReplay(1));
    return this.profilesCache;
  }

  releases(): Observable<ReleaseSummary[]> {
    this.releasesCache ??= this.http.get<ReleaseSummary[]>('/api/v1/knowledge/releases').pipe(shareReplay(1));
    return this.releasesCache;
  }

  statement(id: string): Observable<Statement> {
    return this.http.get<Statement>(`/api/v1/processes/${encodeURIComponent(id)}/statement`);
  }

  saveAnswer(id: string, questionId: string, answer: AnswerRequest): Observable<Statement> {
    return this.http.put<Statement>(
      `/api/v1/processes/${encodeURIComponent(id)}/statement/questions/${encodeURIComponent(questionId)}`, answer);
  }

  coding(id: string): Observable<CodingComparison> {
    return this.http.get<CodingComparison>(`/api/v1/processes/${encodeURIComponent(id)}/coding`);
  }

  saveCodingChanges(id: string, changes: CodingChange[]): Observable<CodingComparison> {
    return this.http.put<CodingComparison>(`/api/v1/processes/${encodeURIComponent(id)}/coding/changes`, { changes });
  }

  completeStatement(id: string): Observable<void> {
    return this.http.post<void>(`/api/v1/processes/${encodeURIComponent(id)}/statement/completion`, null);
  }

  confirm(id: string): Observable<void> {
    return this.http.post<void>(`/api/v1/processes/${encodeURIComponent(id)}/confirmation`, null);
  }

  confirmBatch(ids: string[]): Observable<BatchResult[]> {
    return this.http.post<BatchResult[]>('/api/v1/processes/confirmation', { processIds: ids });
  }

  approve(id: string): Observable<void> {
    return this.http.post<void>(`/api/v1/processes/${encodeURIComponent(id)}/approval`, null);
  }

  reject(id: string, reason: string): Observable<void> {
    return this.http.post<void>(`/api/v1/processes/${encodeURIComponent(id)}/rejection`, { reason });
  }

  /** Die Falleingabe wird als fertiger JSON-Text gesendet, damit Dezimalzahlen exakt bleiben. */
  clarify(id: string, caseInputJson: string): Observable<unknown> {
    return this.http.post(`/api/v1/processes/${encodeURIComponent(id)}/clarification`, caseInputJson, {
      headers: { 'Content-Type': 'application/json' },
    });
  }

  documentBlob(processId: string, documentId: string): Observable<Blob> {
    return this.http.get(`/api/v1/processes/${encodeURIComponent(processId)}/documents/${encodeURIComponent(documentId)}`,
      { responseType: 'blob' });
  }

  pageBlob(processId: string, documentId: string, page: number): Observable<Blob> {
    return this.http.get(
      `/api/v1/processes/${encodeURIComponent(processId)}/documents/${encodeURIComponent(documentId)}/pages/${page}`,
      { responseType: 'blob' });
  }

  queries(): Observable<SavedQueries> {
    return this.http.get<SavedQueries>('/api/v1/queries');
  }

  createQuery(request: SavedQueryRequest): Observable<ServerQuery> {
    return this.http.post<ServerQuery>('/api/v1/queries', request);
  }

  updateQuery(id: string, request: SavedQueryRequest): Observable<ServerQuery> {
    return this.http.put<ServerQuery>(`/api/v1/queries/${encodeURIComponent(id)}`, request);
  }

  deleteQuery(id: string): Observable<void> {
    return this.http.delete<void>(`/api/v1/queries/${encodeURIComponent(id)}`);
  }

  viewPreference(): Observable<{ settings: unknown }> {
    return this.http.get<{ settings: unknown }>('/api/v1/preferences/view');
  }

  saveViewPreference(settings: unknown): Observable<unknown> {
    return this.http.put('/api/v1/preferences/view', { settings });
  }

  workspace(): Observable<Workspace> {
    return this.http.get<Workspace>('/api/v1/workspace');
  }

  createFolder(request: FolderRequest): Observable<Folder> {
    return this.http.post<Folder>('/api/v1/workspace/folders', request);
  }

  updateFolder(id: string, request: FolderRequest): Observable<Folder> {
    return this.http.put<Folder>(`/api/v1/workspace/folders/${encodeURIComponent(id)}`, request);
  }

  deleteFolder(id: string): Observable<void> {
    return this.http.delete<void>(`/api/v1/workspace/folders/${encodeURIComponent(id)}`);
  }

  mark(processIds: string[], command: MarkCommand): Observable<Workspace> {
    return this.http.post<Workspace>('/api/v1/workspace/marks', { processIds, ...command });
  }

  queueColor(queue: string, color: string | null): Observable<void> {
    return this.http.put<void>(`/api/v1/workspace/queue-colors/${encodeURIComponent(queue)}`, { color });
  }
}

/** Gespeicherte Abfrage auf dem Server; {@code definition} ist die Ansicht der Fallliste ohne Namen. */
export interface ServerQuery {
  readonly id: string;
  readonly name: string;
  readonly owner: string;
  readonly sharedWith: 'gutachter' | 'freigabe' | null;
  readonly editable: boolean;
  readonly updatedAt: string;
  readonly definition: unknown;
}
export interface SavedQueries { readonly own: ServerQuery[]; readonly shared: ServerQuery[] }
export interface SavedQueryRequest { name: string; sharedWith: string | null; definition: unknown }
