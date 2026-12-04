import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { de, germanDate, label } from '../de';
import { DocumentMeta, Dossier, DossierEntry, DossierSearch, WorkbenchApi } from './api';

const LEVELS = ['QUESTION', 'CASE', 'OUTSIDE_PERIOD', 'UNASSIGNED', 'DUPLICATE'] as const;
/** Je Gruppe zunächst so viele Zeilen; große Akten bleiben bedienbar. */
const PAGE = 100;

interface Row {
  readonly entry: DossierEntry;
  readonly doc: DocumentMeta | undefined;
  readonly title: string;
  readonly classLabel: string;
  readonly reasons: string;
}

/**
 * Aktensichtung: die Akte nach dem Auftrag geordnet, mit Grund je Dokument. Die Ordnung kommt vom Server; hier wird
 * nur gefiltert und angezeigt. Welche Dokumente geöffnet wurden, gilt nur für die Sitzung und wird nicht gespeichert.
 */
@Component({
  selector: 'nc-dossier',
  templateUrl: './dossier.html',
})
export class DossierView {
  readonly processId = input.required<string>();
  readonly documents = input.required<readonly DocumentMeta[]>();
  readonly openDocument = output<{ documentId: string; page: number }>();

  protected readonly t = de.dossier;
  protected readonly levels = LEVELS;
  protected readonly date = germanDate;
  private readonly api = inject(WorkbenchApi);
  private loading?: Subscription;
  private searching?: Subscription;

  protected readonly dossier = signal<Dossier | null>(null);
  protected readonly failed = signal(false);
  protected readonly filter = signal('');
  /** Im Folgeauftrag nur Dokumente zeigen, die nicht schon im Vorauftrag vorlagen. Gilt nur für die Sitzung. */
  protected readonly onlyNew = signal(false);
  protected readonly open = signal<Record<string, boolean>>({ QUESTION: true });
  protected readonly limit = signal<Record<string, number>>({});
  protected readonly read = signal<ReadonlySet<string>>(new Set());
  protected readonly query = signal('');
  protected readonly search = signal<{ state: 'idle' | 'loading' | 'failed' | 'short' } | { state: 'ready'; value: DossierSearch }>({ state: 'idle' });

  /** Fundstellen mit Titel und Ausschnitt; Treffer im Ausschnitt als markierte Teile, nie als HTML. */
  protected readonly hits = computed(() => {
    const s = this.search();
    if (s.state !== 'ready') return [];
    const { markStart, markEnd } = s.value;
    return s.value.hits.map((h) => {
      const doc = this.byId().get(h.documentId);
      const parts: { text: string; mark: boolean }[] = [];
      for (const [i, chunk] of h.snippet.split(markStart).entries()) {
        if (i === 0) { if (chunk) parts.push({ text: chunk, mark: false }); continue; }
        const end = chunk.indexOf(markEnd);
        if (end < 0) { parts.push({ text: chunk, mark: false }); continue; }
        parts.push({ text: chunk.slice(0, end), mark: true });
        if (end + markEnd.length < chunk.length) parts.push({ text: chunk.slice(end + markEnd.length), mark: false });
      }
      const code = doc?.documentClass ?? null;
      return { ...h, title: doc?.title ?? h.documentId, classLabel: code ? this.classText(code) : '', parts };
    });
  });

  private readonly byId = computed(() => new Map(this.documents().map((d) => [d.id, d])));

  protected readonly classLabels = computed(() => this.dossier()?.profile?.documentClasses ?? {});

  protected readonly groups = computed(() => {
    const d = this.dossier();
    const result: Record<string, Row[]> = Object.fromEntries(LEVELS.map((l) => [l, [] as Row[]]));
    if (!d) return result;
    const needle = this.filter().trim().toLocaleLowerCase('de-DE');
    const onlyNew = this.onlyNew();
    for (const entry of d.entries) {
      if (onlyNew && entry.reasons.some((r) => r.kind === 'PREVIOUS_ORDER')) continue;
      const doc = this.byId().get(entry.documentId);
      const title = doc?.title ?? entry.documentId;
      const code = doc?.documentClass ?? null;
      const classLabel = code ? `${label(this.classLabels(), code, code)} (${code})` : '';
      if (needle && !`${title} ${classLabel}`.toLocaleLowerCase('de-DE').includes(needle)) continue;
      result[entry.level]?.push({ entry, doc, title, classLabel, reasons: this.reasonText(entry) });
    }
    return result;
  });

  protected readonly total = computed(() => this.dossier()?.entries.length ?? 0);

  constructor() {
    effect(() => {
      const id = this.processId();
      untracked(() => this.load(id));
    });
    inject(DestroyRef).onDestroy(() => { this.loading?.unsubscribe(); this.searching?.unsubscribe(); });
  }

  private load(id: string): void {
    this.loading?.unsubscribe();
    this.dossier.set(null);
    this.failed.set(false);
    this.read.set(new Set());
    this.limit.set({});
    this.onlyNew.set(false);
    this.closeSearch();
    this.loading = this.api.dossier(id).subscribe({
      next: (d) => this.dossier.set(d),
      error: () => this.failed.set(true),
    });
  }

  protected toggle(level: string): void {
    this.open.update((o) => ({ ...o, [level]: !o[level] }));
  }

  protected isOpen(level: string): boolean {
    return !!this.open()[level] || this.filter().trim() !== '';
  }

  protected visible(level: string): Row[] {
    return this.groups()[level].slice(0, this.limit()[level] ?? PAGE);
  }

  protected more(level: string): number {
    return Math.max(0, this.groups()[level].length - (this.limit()[level] ?? PAGE));
  }

  protected showMore(level: string): void {
    this.limit.update((l) => ({ ...l, [level]: (l[level] ?? PAGE) + PAGE * 5 }));
  }

  protected show(documentId: string, page = 1): void {
    this.read.update((r) => new Set([...r, documentId]));
    this.openDocument.emit({ documentId, page });
  }

  protected runSearch(event: Event): void {
    event.preventDefault();
    const q = this.query().trim();
    this.searching?.unsubscribe();
    if (q.length < 2) { this.search.set({ state: 'short' }); return; }
    this.search.set({ state: 'loading' });
    this.searching = this.api.dossierSearch(this.processId(), q).subscribe({
      next: (value) => this.search.set({ state: 'ready', value }),
      error: () => this.search.set({ state: 'failed' }),
    });
  }

  protected closeSearch(): void {
    this.searching?.unsubscribe();
    this.query.set('');
    this.search.set({ state: 'idle' });
  }

  protected classText(code: string): string {
    return `${label(this.classLabels(), code, code)}`;
  }

  /** Bereich der Kodierung, nach dem eine Frage fragt (Prüfumfang). */
  protected scopeText(target: string): string {
    return label(de.coding.sections, target, target);
  }

  protected topicText(topic: string): string {
    return label(this.dossier()?.profile?.topics ?? {}, topic, topic);
  }

  protected requestState(state: string): string {
    return label(this.t.requestStates, state, state);
  }

  protected format(template: string, value: string | number): string {
    return template.replace('{0}', String(value));
  }

  private reasonText(entry: DossierEntry): string {
    return entry.reasons
      .filter((r) => r.kind !== 'DOCUMENT_CLASS')
      .map((r) => {
        const template = label(this.t.reasons, r.kind, r.kind);
        if ((r.kind === 'SAME_CONTENT' || r.kind === 'SIMILAR_CONTENT') && r.value) return this.format(template, this.byId().get(r.value)?.title ?? r.value);
        return this.format(template, r.value ?? '');
      })
      .join(' · ');
  }
}
