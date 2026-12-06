import { Injectable } from '@angular/core';
import { ProcessSummary } from './api';
import { Clause, storableClauses } from './query';

/** Spalten der Fallliste. Die Fachwerte kommen aus der API; hier wird nur angezeigt, sortiert und gefiltert. */
export const COLUMN_IDS = ['subject', 'number', 'status', 'request', 'orderType', 'next', 'result', 'received', 'expires', 'missing', 'documents', 'confirmedBy', 'release', 'system', 'folder'] as const;
export type ColumnId = (typeof COLUMN_IDS)[number];

/** Breite je Spalte in Pixeln; der Vorgang bekommt den Rest, mindestens aber diese Breite. */
export const COLUMN_WIDTHS: Readonly<Record<ColumnId, number>> = {
  subject: 200, number: 130, status: 190, request: 180, orderType: 150, next: 180, result: 230, received: 140, expires: 140,
  missing: 120, documents: 90, confirmedBy: 140, release: 210, system: 140, folder: 160,
};

/** Kennung der Plattform-Testfälle (Massenfälle); wie „Plattformfälle einbeziehen“ im bisherigen Fallexplorer. */
export const PLATFORM_SYSTEM = 'plattform-demo';

export const DEFAULT_COLUMNS: readonly ColumnId[] = ['subject', 'number', 'status', 'request', 'next', 'result', 'documents'];

/** Spalten, deren Filter eine Auswahlliste statt Freitext anbietet. */
export const SELECT_COLUMNS: ReadonlySet<ColumnId> = new Set<ColumnId>(['status', 'request', 'orderType', 'result', 'release', 'system', 'folder']);

/**
 * Filter auf diesen Spalten können Personennamen enthalten. Sie gelten nur in der laufenden Sitzung
 * und werden weder im Browser gespeichert noch in Abfragen übernommen.
 */
export const SESSION_ONLY_FILTERS: ReadonlySet<ColumnId> = new Set<ColumnId>(['subject']);

export interface SortState { readonly key: ColumnId; readonly asc: boolean }
export type Filters = Partial<Record<ColumnId, string>>;

export interface SavedQuery {
  readonly name: string;
  readonly queue: string;
  readonly columns: readonly ColumnId[];
  readonly filters: Filters;
  /** Bedingungen des Abfrage-Editors; ohne Namensfelder. */
  readonly clauses: readonly Clause[];
  readonly sort: SortState;
}

export type PreviewPosition = 'bottom' | 'right';
export type Density = 'normal' | 'compact' | 'comfortable';
export const DENSITIES: readonly Density[] = ['normal', 'compact', 'comfortable'];
export const PREVIEW_MIN = 25;
export const PREVIEW_MAX = 75;

export interface ViewSettings {
  readonly columns: readonly ColumnId[];
  readonly rowColors: boolean;
  readonly showFilters: boolean;
  /** Vorschau der Fallakte neben der Liste; ausgeblendet hat die Liste den ganzen Platz (F4). */
  readonly showDetails: boolean;
  /** Lage der Vorschau wie im bisherigen Fallexplorer: unten (Standard) oder rechts. */
  readonly previewPosition: PreviewPosition;
  /** Anteil der Vorschau am Arbeitsbereich in Prozent. */
  readonly previewSize: number;
  /** Zeilendichte der Liste wie im bisherigen Fallexplorer. */
  readonly density: Density;
  /** Explorer (Körbe und Ablage) links ein- oder ausgeblendet. */
  readonly showNav: boolean;
  /** Plattformfälle (Massen- und Technikfälle der Demo) einbeziehen. */
  readonly includePlatform: boolean;
  readonly sort: SortState;
  readonly queries: readonly SavedQuery[];
}

export const DEFAULT_VIEW: ViewSettings = {
  columns: DEFAULT_COLUMNS,
  rowColors: true,
  showFilters: true,
  showDetails: true,
  previewPosition: 'bottom',
  previewSize: 45,
  density: 'normal',
  showNav: true,
  includePlatform: false,
  sort: { key: 'number', asc: true },
  queries: [],
};

/**
 * Farbton einer Zeile nach Bearbeitungsstand, wie im bisherigen Fallexplorer:
 * grün bereit, gelb Angaben fehlen, orange Gegenprüfung, rot technische Klärung, lila Unterlagensichtung, grau erledigt.
 */
export function rowTone(p: Pick<ProcessSummary, 'state' | 'outcome'>): 'ready' | 'missing' | 'conflict' | 'technical' | 'documents' | 'done' {
  switch (p.state) {
    case 'IN_CLARIFICATION': return p.outcome === 'HUMAN_REVIEW' ? 'conflict' : 'missing';
    case 'IN_CONFLICT_REVIEW': return 'conflict';
    case 'TECHNICAL_CLARIFICATION': return 'technical';
    case 'DOCUMENT_REVIEW': return 'documents';
    case 'DISPATCHED': case 'CLOSED': return 'done';
    default: return 'ready';
  }
}

/**
 * Ansicht im Browser für ältere Server ohne Kontospeicher und als Quelle für die einmalige Übernahme ins Konto.
 * Speicher kann fehlen oder gesperrt sein; dann gilt der Standard.
 */
@Injectable({ providedIn: 'root' })
export class ViewStore {
  load(username: string): ViewSettings {
    try {
      const raw = globalThis.localStorage?.getItem(this.key(username));
      return raw ? sanitize(JSON.parse(raw)) : DEFAULT_VIEW;
    } catch {
      return DEFAULT_VIEW;
    }
  }

  save(username: string, view: ViewSettings): void {
    try {
      globalThis.localStorage?.setItem(this.key(username), JSON.stringify(view));
    } catch {
      // Ohne Speicher bleibt die Ansicht nur für diese Sitzung erhalten.
    }
  }

  has(username: string): boolean {
    try {
      return globalThis.localStorage?.getItem(this.key(username)) != null;
    } catch {
      return false;
    }
  }

  clear(username: string): void {
    try {
      globalThis.localStorage?.removeItem(this.key(username));
    } catch {
      // nichts zu tun
    }
  }

  private key(username: string): string {
    return `normacase.workbench.view.v2.${username}`;
  }
}

export function clampPreview(v: unknown): number {
  const n = typeof v === 'number' && Number.isFinite(v) ? Math.round(v) : DEFAULT_VIEW.previewSize;
  return Math.min(PREVIEW_MAX, Math.max(PREVIEW_MIN, n));
}

const isColumn = (v: unknown): v is ColumnId => typeof v === 'string' && (COLUMN_IDS as readonly string[]).includes(v);

function columns(v: unknown): ColumnId[] {
  const list = Array.isArray(v) ? [...new Set(v.filter(isColumn))] : [];
  return list.length ? list : [...DEFAULT_COLUMNS];
}

function sort(v: unknown): SortState {
  const s = v as { key?: unknown; asc?: unknown } | null;
  return s && isColumn(s.key) ? { key: s.key, asc: s.asc !== false } : DEFAULT_VIEW.sort;
}

/** Nur bekannte, unkritische Filter übernehmen; Texte begrenzt. */
export function storableFilters(v: unknown): Filters {
  const out: Filters = {};
  if (!v || typeof v !== 'object') return out;
  for (const [k, value] of Object.entries(v)) {
    if (isColumn(k) && !SESSION_ONLY_FILTERS.has(k) && typeof value === 'string' && value.trim()) out[k] = value.slice(0, 100);
  }
  return out;
}

export function sanitize(v: unknown): ViewSettings {
  const o = (v && typeof v === 'object' ? v : {}) as Record<string, unknown>;
  const queries = Array.isArray(o['queries']) ? o['queries'] : [];
  return {
    columns: columns(o['columns']),
    rowColors: o['rowColors'] !== false,
    showFilters: o['showFilters'] !== false,
    showDetails: o['showDetails'] !== false,
    previewPosition: o['previewPosition'] === 'right' ? 'right' : 'bottom',
    previewSize: clampPreview(o['previewSize']),
    density: DENSITIES.includes(o['density'] as Density) ? (o['density'] as Density) : 'normal',
    showNav: o['showNav'] !== false,
    includePlatform: o['includePlatform'] === true,
    sort: sort(o['sort']),
    queries: queries.map((q) => savedQuery(q)).filter((q): q is SavedQuery => q !== null).slice(0, 20),
  };
}

/** Eine gespeicherte Abfrage aus Browser oder Server; unbekannte Felder und Namensfilter fallen weg. */
export function savedQuery(v: unknown, name?: string): SavedQuery | null {
  if (!v || typeof v !== 'object') return null;
  const q = v as Record<string, unknown>;
  const label = name ?? q['name'];
  if (typeof label !== 'string' || typeof q['queue'] !== 'string') return null;
  return {
    name: label.slice(0, 60),
    queue: String(q['queue']),
    columns: columns(q['columns']),
    filters: storableFilters(q['filters']),
    clauses: storableClauses(q['clauses']),
    sort: sort(q['sort']),
  };
}

/** Darstellung ohne Abfragen, wie sie das Konto speichert ({@code PUT /api/v1/preferences/view}). */
export function displaySettings(v: ViewSettings): Omit<ViewSettings, 'queries'> {
  return {
    columns: v.columns, rowColors: v.rowColors, showFilters: v.showFilters, showDetails: v.showDetails,
    previewPosition: v.previewPosition, previewSize: v.previewSize, density: v.density, showNav: v.showNav,
    includePlatform: v.includePlatform, sort: v.sort,
  };
}
