import type { ColumnId } from './case-view';
// Nur zur Laufzeit einer Funktion gelesen: case-view importiert dieses Modul ebenfalls.
import { SESSION_ONLY_FILTERS } from './case-view';

/**
 * Abfrage-Editor wie in Azure DevOps: Bedingungen aus Feld, Operator und Wert, verknüpft mit Und/Oder, aufeinander
 * folgende Bedingungen in Klammern gruppierbar. Ausgewertet wird im Browser auf den geladenen Vorgängen; die
 * Bedingungen enthalten nur Anzeigewerte der Liste, keine Fallinhalte.
 *
 * Auswertung: Klammern zuerst, dann Und vor Oder (wie in der Mathematik). Bedingungen ohne Wert zählen nicht mit,
 * damit eine halb ausgefüllte Zeile die Liste nicht leert.
 */

/** Felder: alle Spalten der Fallliste und die Arbeitsliste. */
export type QueryField = ColumnId | 'queue';

export type FieldKind = 'text' | 'number' | 'date';
export type QueryOp = 'contains' | 'is' | 'isNot' | 'eq' | 'lt' | 'gt' | 'between' | 'next';
export type Join = 'and' | 'or';

export const FIELD_KIND: Readonly<Record<QueryField, FieldKind>> = {
  queue: 'text', subject: 'text', number: 'text', status: 'text', request: 'text', orderType: 'text', next: 'text', result: 'text',
  received: 'date', expires: 'date', missing: 'number', documents: 'number', confirmedBy: 'text', release: 'text',
  system: 'text', folder: 'text',
};

/** Reihenfolge im Editor: Arbeitsliste, dann die Spalten der Fallliste. */
export const QUERY_FIELDS = Object.keys(FIELD_KIND) as readonly QueryField[];

export const OPERATORS: Readonly<Record<FieldKind, readonly QueryOp[]>> = {
  text: ['contains', 'is', 'isNot'],
  number: ['eq', 'lt', 'gt', 'between'],
  date: ['eq', 'lt', 'gt', 'between', 'next'],
};

/**
 * Eine Zeile des Editors. {@code join} verknüpft mit der vorigen Zeile (bei der ersten ohne Bedeutung).
 * {@code grouped}: Die Zeile gehört mit der vorigen in dieselbe Klammer. {@code value2} nur bei „zwischen“.
 * Datumswerte als JJJJ-MM-TT, „in den nächsten N Tagen“ mit N als Zahl.
 */
export interface Clause {
  readonly join: Join;
  readonly grouped: boolean;
  readonly field: QueryField;
  readonly op: QueryOp;
  readonly value: string;
  readonly value2: string;
}

/** Wert eines Vorgangs für ein Feld: Anzeigetext, Zahl oder Kalendertag (JJJJ-MM-TT). */
export interface FieldValue {
  readonly text: string;
  readonly number?: number | null;
  readonly day?: string | null;
}

export const MAX_CLAUSES = 20;
export const MAX_VALUE = 100;

export function newClause(field: QueryField = 'status'): Clause {
  return { join: 'and', grouped: false, field, op: OPERATORS[FIELD_KIND[field]][0], value: '', value2: '' };
}

/** Ist die Zeile vollständig genug, um zu zählen? */
export function complete(c: Clause): boolean {
  if (!c.value.trim()) return false;
  if (c.op === 'between' && !c.value2.trim()) return false;
  if (FIELD_KIND[c.field] === 'number' || c.op === 'next') return parseNumber(c.value) !== null && (c.op !== 'between' || parseNumber(c.value2) !== null);
  return true;
}

/** Erfüllt der Vorgang die Bedingungen? Ohne vollständige Bedingung immer wahr. */
export function matches(clauses: readonly Clause[], value: (field: QueryField) => FieldValue, today: string): boolean {
  const active = clauses.filter(complete);
  if (!active.length) return true;
  // Klammern auflösen: Eine Zeile ohne „grouped“ beginnt einen neuen Term; ihr join verbindet den Term nach außen.
  const terms: { join: Join; value: boolean }[] = [];
  let group: { join: Join; value: boolean }[] = [];
  let groupJoin: Join = 'and';
  const flush = () => { if (group.length) terms.push({ join: groupJoin, value: andBeforeOr(group) }); };
  active.forEach((c, i) => {
    const v = test(c, value(c.field), today);
    if (i === 0 || !c.grouped) {
      flush();
      group = [{ join: 'and', value: v }];
      groupJoin = c.join;
    } else {
      group.push({ join: c.join, value: v });
    }
  });
  flush();
  return andBeforeOr(terms);
}

/** Und bindet stärker als Oder: Oder trennt Ketten, jede Kette muss ganz erfüllt sein. */
function andBeforeOr(items: readonly { join: Join; value: boolean }[]): boolean {
  let any = false;
  let chain = true;
  items.forEach((item, i) => {
    if (i > 0 && item.join === 'or') {
      any ||= chain;
      chain = true;
    }
    chain &&= item.value;
  });
  return any || chain;
}

function test(c: Clause, v: FieldValue, today: string): boolean {
  switch (FIELD_KIND[c.field]) {
    case 'text': {
      const text = norm(v.text);
      const needle = norm(c.value);
      return c.op === 'contains' ? text.includes(needle) : c.op === 'is' ? text === needle : text !== needle;
    }
    case 'number': {
      const n = v.number ?? null;
      const a = parseNumber(c.value);
      if (n === null || a === null) return false;
      return compare(n - a, c.op, () => {
        const b = parseNumber(c.value2);
        return b !== null && n >= Math.min(a, b) && n <= Math.max(a, b);
      });
    }
    case 'date': {
      const day = v.day ?? null;
      if (!day) return false;
      if (c.op === 'next') {
        const n = parseNumber(c.value);
        return n !== null && day >= today && day <= addDays(today, Math.max(0, Math.floor(n)));
      }
      const a = c.value.trim();
      return compare(day.localeCompare(a), c.op, () => {
        const b = c.value2.trim();
        const [lo, hi] = a <= b ? [a, b] : [b, a];
        return day >= lo && day <= hi;
      });
    }
  }
}

function compare(diff: number, op: QueryOp, between: () => boolean): boolean {
  switch (op) {
    case 'eq': return diff === 0;
    case 'lt': return diff < 0;
    case 'gt': return diff > 0;
    case 'between': return between();
    default: return false;
  }
}

function norm(s: string): string {
  return s.trim().toLocaleLowerCase('de-DE');
}

export function parseNumber(s: string): number | null {
  const t = s.trim().replace(',', '.');
  if (!/^-?\d+(\.\d+)?$/.test(t)) return null;
  return Number(t);
}

/** Kalendertag plus n Tage, ohne Zeitzonenverschiebung (Rechnung in UTC auf dem reinen Datum). */
export function addDays(day: string, n: number): string {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}

/** Kalendertag eines Zeitpunkts in deutscher Zeit, wie Fristen in NormaCase gelten. */
export function berlinDay(iso: string | null | undefined): string | null {
  if (!iso) return null;
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return null;
  return d.toLocaleDateString('sv-SE', { timeZone: 'Europe/Berlin' });
}

const isField = (v: unknown): v is QueryField => typeof v === 'string' && (QUERY_FIELDS as readonly string[]).includes(v);

/**
 * Bedingungen, die gespeichert werden dürfen: nur bekannte Felder und passende Operatoren, Werte begrenzt.
 * Bedingungen auf Namensfelder ({@link SESSION_ONLY_FILTERS}) gelten nur in der Sitzung und fallen hier heraus.
 */
export function storableClauses(v: unknown): Clause[] {
  if (!Array.isArray(v)) return [];
  const out: Clause[] = [];
  for (const raw of v.slice(0, MAX_CLAUSES)) {
    if (!raw || typeof raw !== 'object') continue;
    const o = raw as Record<string, unknown>;
    if (!isField(o['field']) || SESSION_ONLY_FILTERS.has(o['field'] as ColumnId)) continue;
    const field = o['field'];
    const op = OPERATORS[FIELD_KIND[field]].includes(o['op'] as QueryOp) ? (o['op'] as QueryOp) : OPERATORS[FIELD_KIND[field]][0];
    out.push({
      join: o['join'] === 'or' ? 'or' : 'and',
      grouped: o['grouped'] === true && out.length > 0,
      field,
      op,
      value: typeof o['value'] === 'string' ? o['value'].slice(0, MAX_VALUE) : '',
      value2: typeof o['value2'] === 'string' ? o['value2'].slice(0, MAX_VALUE) : '',
    });
  }
  return out;
}

/** Zahl der Bedingungen, die gerade wirken. */
export function activeCount(clauses: readonly Clause[]): number {
  return clauses.filter(complete).length;
}
