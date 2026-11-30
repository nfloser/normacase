import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { de } from '../de';
import { CodingChange, CodingComparison, CodingTarget, Grouping, WorkbenchApi } from './api';

const TARGETS: readonly CodingTarget[] = ['MAIN_DIAGNOSIS', 'SECONDARY_DIAGNOSIS', 'PROCEDURE'];

interface Row {
  /** Kode des Krankenhauses; {@code null} bei hinzugefügten Kodes. */
  readonly hospital: string | null;
  /** Kode des MD; {@code null} bei gestrichenen Kodes. */
  readonly assessor: string | null;
  readonly change: CodingChange | null;
}

/** Offener Editor: neuen Kode für einen Kode des Krankenhauses oder einen zusätzlichen Kode eingeben. */
interface Editing { readonly target: CodingTarget; readonly fromCode: string | null }

/**
 * Kodiervergleich: Krankenhaus gegen Medizinischen Dienst. Ersetzen, Hinzufügen und Streichen sind getrennte
 * Handlungen und bleiben in der Gegenüberstellung als solche sichtbar. Die Auswirkung kommt vom Grouper des Servers;
 * hier wird nichts gruppiert oder gerechnet, nur angezeigt.
 */
@Component({
  selector: 'nc-coding',
  templateUrl: './coding.html',
})
export class CodingView {
  readonly processId = input.required<string>();
  /** Bearbeitungszustand; ändert er sich, wird neu geladen. */
  readonly state = input<string>('');
  /** Nach jeder gespeicherten Änderung; die Stellungnahme prüft dann neu. */
  readonly changed = output<void>();

  protected readonly t = de.coding;
  protected readonly targets = TARGETS;
  private readonly api = inject(WorkbenchApi);
  private loading?: Subscription;
  private saving?: Subscription;

  protected readonly coding = signal<CodingComparison | null>(null);
  protected readonly editing = signal<Editing | null>(null);
  protected readonly draft = signal('');
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);

  /** Zeilen je Abschnitt: Kodes des Krankenhauses in ihrer Reihenfolge, danach hinzugefügte. */
  protected readonly rows = computed<Record<string, Row[]>>(() => {
    const c = this.coding();
    const out: Record<string, Row[]> = {};
    if (!c) return out;
    for (const target of TARGETS) {
      const hospital = target === 'MAIN_DIAGNOSIS' ? [c.hospital.mainDiagnosis]
        : target === 'SECONDARY_DIAGNOSIS' ? c.hospital.secondaryDiagnoses : c.hospital.procedures;
      const changes = c.changes.filter((ch) => ch.target === target);
      const rows: Row[] = hospital.map((code) => {
        const change = changes.find((ch) => ch.fromCode === code) ?? null;
        return { hospital: code, assessor: change ? change.toCode : code, change };
      });
      for (const added of changes.filter((ch) => ch.kind === 'ADD')) rows.push({ hospital: null, assessor: added.toCode, change: added });
      out[target] = rows;
    }
    return out;
  });

  constructor() {
    effect(() => {
      const id = this.processId();
      this.state();
      untracked(() => this.load(id));
    });
    inject(DestroyRef).onDestroy(() => {
      this.loading?.unsubscribe();
      this.saving?.unsubscribe();
    });
  }

  private load(id: string): void {
    this.loading?.unsubscribe();
    this.coding.set(null);
    this.editing.set(null);
    this.error.set(null);
    // 404: Der Auftrag bringt keine Kodierung mit; dann gibt es nichts anzuzeigen.
    this.loading = this.api.coding(id).subscribe({ next: (c) => this.coding.set(c), error: () => this.coding.set(null) });
  }

  protected startReplace(target: CodingTarget, fromCode: string): void {
    this.open({ target, fromCode });
  }

  protected startAdd(target: CodingTarget): void {
    this.open({ target, fromCode: null });
  }

  private open(editing: Editing): void {
    this.editing.set(editing);
    this.draft.set('');
    this.error.set(null);
    queueMicrotask(() => document.getElementById(this.inputId())?.focus());
  }

  protected inputId(): string {
    const e = this.editing();
    return e ? `coding-${e.target.toLowerCase()}-${e.fromCode ?? 'new'}` : '';
  }

  protected isEditing(target: CodingTarget, fromCode: string | null): boolean {
    const e = this.editing();
    return !!e && e.target === target && e.fromCode === fromCode;
  }

  protected submit(): void {
    const e = this.editing();
    const code = normalize(this.draft());
    if (!e || !code) return;
    if (e.target === 'MAIN_DIAGNOSIS' && e.fromCode && this.isUnchangedSecondary(code)) {
      this.save([...this.changes(), ...swap(e.fromCode, code)]);
      return;
    }
    const change: CodingChange = e.fromCode
      ? { kind: 'REPLACE', target: e.target, fromCode: e.fromCode, toCode: code }
      : { kind: 'ADD', target: e.target, fromCode: null, toCode: code };
    this.save([...this.changes(), change]);
  }

  /** Nebendiagnose wird Hauptdiagnose und umgekehrt; beide Ersetzungen in einem Schritt. */
  protected promote(code: string): void {
    const c = this.coding();
    if (!c) return;
    this.save([...this.changes(), ...swap(c.hospital.mainDiagnosis, code)]);
  }

  /** Tausch nur, solange weder Hauptdiagnose noch diese Nebendiagnose schon geändert sind. */
  protected canPromote(code: string): boolean {
    const c = this.coding();
    return !!c && this.isUnchangedSecondary(code) && !c.changes.some((ch) => ch.target === 'MAIN_DIAGNOSIS');
  }

  private isUnchangedSecondary(code: string): boolean {
    const c = this.coding();
    return !!c && c.hospital.secondaryDiagnoses.includes(code)
      && !c.changes.some((ch) => ch.target === 'SECONDARY_DIAGNOSIS' && ch.fromCode === code);
  }

  protected remove(target: CodingTarget, fromCode: string): void {
    this.save([...this.changes(), { kind: 'REMOVE', target, fromCode, toCode: null }]);
  }

  /** Ein Tausch besteht aus zwei Ersetzungen; Rückgängig an einer Zeile nimmt beide zurück. */
  protected undo(change: CodingChange): void {
    const partner = this.swapPartner(change);
    this.save(this.changes().filter((c) => c !== change && c !== partner));
  }

  private swapPartner(change: CodingChange): CodingChange | undefined {
    if (change.kind !== 'REPLACE') return undefined;
    const other = change.target === 'MAIN_DIAGNOSIS' ? 'SECONDARY_DIAGNOSIS' : change.target === 'SECONDARY_DIAGNOSIS' ? 'MAIN_DIAGNOSIS' : null;
    return other ? this.changes().find((c) => c.kind === 'REPLACE' && c.target === other
      && c.fromCode === change.toCode && c.toCode === change.fromCode) : undefined;
  }

  /** Teil eines Tauschs? Dann zeigt die Tabelle „getauscht“ statt „ersetzt“. */
  protected swapped(change: CodingChange | null): boolean {
    return !!change && !!this.swapPartner(change);
  }

  protected cancel(): void {
    this.editing.set(null);
    this.error.set(null);
  }

  private changes(): CodingChange[] {
    return [...(this.coding()?.changes ?? [])];
  }

  private save(changes: CodingChange[]): void {
    this.saving?.unsubscribe();
    this.busy.set(true);
    this.error.set(null);
    this.saving = this.api.saveCodingChanges(this.processId(), changes).subscribe({
      next: (c) => {
        this.busy.set(false);
        this.editing.set(null);
        this.coding.set(c);
        this.changed.emit();
      },
      error: (err: unknown) => {
        this.busy.set(false);
        const detail = err instanceof HttpErrorResponse && typeof err.error?.detail === 'string' ? err.error.detail : null;
        this.error.set(detail ?? this.t.failed);
      },
    });
  }

  protected weight(value: string | null): string {
    return value === null ? '' : this.t.weight.replace('{0}', germanDecimalText(value));
  }

  protected money(value: string | null): string {
    return value === null ? '' : `${germanDecimalText(value, true)} €`;
  }

  protected signedMoney(value: string): string {
    return (value.startsWith('-') ? '−' : value === '0.00' ? '±' : '+') + this.money(value.replace(/^-/, ''));
  }

  protected signedWeight(value: string): string {
    return (value.startsWith('-') ? '−' : '+') + germanDecimalText(value.replace(/^-/, ''));
  }

  protected grouped(g: Grouping): boolean {
    return g.status === 'GROUPED';
  }
}

function swap(main: string, secondary: string): CodingChange[] {
  return [
    { kind: 'REPLACE', target: 'MAIN_DIAGNOSIS', fromCode: main, toCode: secondary },
    { kind: 'REPLACE', target: 'SECONDARY_DIAGNOSIS', fromCode: secondary, toCode: main },
  ];
}

function normalize(code: string): string {
  return code.trim().toUpperCase().replace(/\s+/g, '').replace(/^([1-9]-[0-9.]+)([A-Z]+)$/, (_, a: string, b: string) => a + b.toLowerCase());
}

/** Dezimaltext mit Punkt in deutsche Schreibweise; Tausenderpunkte nur bei Beträgen. Keine Gleitkommarechnung. */
function germanDecimalText(value: string, thousands = false): string {
  const [int, frac] = value.split('.');
  const grouped = thousands ? int.replace(/\B(?=(\d{3})+(?!\d))/g, '.') : int;
  return frac === undefined ? grouped : `${grouped},${frac}`;
}
