import { Injectable } from '@angular/core';
import { ProcessSummary } from './api';
import { Clause, storableClauses } from './query';

/** case list columns, domain values come from the API and are only shown, sorted and filtered here */
export const COLUMN_IDS = ['subject', 'number', 'status', 'request', 'orderType', 'next', 'result', 'received', 'expires', 'missing', 'documents', 'confirmedBy', 'release', 'system', 'folder'] as const;
export type ColumnId = (typeof COLUMN_IDS)[number];

/** width per column in pixels, the process column gets the rest but at least this width */
export const COLUMN_WIDTHS: Readonly<Record<ColumnId, number>> = {
  subject: 200, number: 130, status: 190, request: 180, orderType: 150, next: 180, result: 230, received: 140, expires: 140,
  missing: 120, documents: 90, confirmedBy: 140, release: 210, system: 140, folder: 160,
};

/** ID of the platform test cases, bulk cases, like include platform cases in the former case explorer */
export const PLATFORM_SYSTEM = 'plattform-demo';

export const DEFAULT_COLUMNS: readonly ColumnId[] = ['subject', 'number', 'status', 'request', 'next', 'result', 'documents'];

/** columns whose filter offers a picklist instead of free text */
export const SELECT_COLUMNS: ReadonlySet<ColumnId> = new Set<ColumnId>(['status', 'request', 'orderType', 'result', 'release', 'system', 'folder']);

/**
 * filters on these columns may hold person names
 * they only apply in the running session and are neither stored in the browser nor taken into queries
 */
export const SESSION_ONLY_FILTERS: ReadonlySet<ColumnId> = new Set<ColumnId>(['subject']);

export interface SortState { readonly key: ColumnId; readonly asc: boolean }
export type Filters = Partial<Record<ColumnId, string>>;

export interface SavedQuery {
  readonly name: string;
  readonly queue: string;
  readonly columns: readonly ColumnId[];
  readonly filters: Filters;
  /** query editor conditions without name fields */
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
  /** case file preview next to the list, hidden gives the list the whole space, F4 */
  readonly showDetails: boolean;
  /** preview position as in the former case explorer, bottom by default or right */
  readonly previewPosition: PreviewPosition;
  /** share of the preview in the work area in percent */
  readonly previewSize: number;
  /** row density of the list as in the former case explorer */
  readonly density: Density;
  /** explorer with queues and my files shown or hidden on the left */
  readonly showNav: boolean;
  /** include platform cases, bulk and technical cases of the demo */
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
 * row tint by processing state as in the former case explorer
 * green ready, yellow data missing, orange cross check, red technical clarification, purple document review, grey done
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
 * view in the browser for older servers without account storage and as source for the one time move into the account
 * storage may be missing or blocked, then the default applies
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
      // without storage the view only lasts for this session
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
      // nothing to do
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

/** take over only known harmless filters, texts are limited */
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

/** a saved query from browser or server, unknown fields and name filters are dropped */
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

/** display without queries as the account stores it, {@code PUT /api/v1/preferences/view} */
export function displaySettings(v: ViewSettings): Omit<ViewSettings, 'queries'> {
  return {
    columns: v.columns, rowColors: v.rowColors, showFilters: v.showFilters, showDetails: v.showDetails,
    previewPosition: v.previewPosition, previewSize: v.previewSize, density: v.density, showNav: v.showNav,
    includePlatform: v.includePlatform, sort: v.sort,
  };
}
