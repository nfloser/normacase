import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { de } from '../de';
import { CodingChange, CodingComparison, CodingTarget, Grouping, WorkbenchApi } from './api';

const TARGETS: readonly CodingTarget[] = ['MAIN_DIAGNOSIS', 'SECONDARY_DIAGNOSIS', 'PROCEDURE'];

interface Row {
  /** hospital code, {@code null} for added codes */
  readonly hospital: string | null;
  /** MD code, {@code null} for removed codes */
  readonly assessor: string | null;
  readonly change: CodingChange | null;
}

/** open editor to enter a new code for a hospital code or an extra code */
interface Editing { readonly target: CodingTarget; readonly fromCode: string | null }

/**
 * coding comparison hospital against MD
 * replace, add and remove are separate actions and stay visible as such in the comparison
 * the impact comes from the server grouper, nothing is grouped or computed here, only shown
 */
@Component({
  selector: 'nc-coding',
  templateUrl: './coding.html',
  imports: [NgTemplateOutlet],
})
export class CodingView {
  readonly processId = input.required<string>();
  /** processing state, reload when it changes */
  readonly state = input<string>('');
  /** after every saved change, the statement checks again then */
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
  /** part outside the scope currently being asked about and what should happen afterwards */
  protected readonly asking = signal<{ readonly target: CodingTarget; readonly run: () => void } | null>(null);
  /** parts the assessor wants to edit despite no question, valid until reload */
  private readonly confirmed = signal<ReadonlySet<CodingTarget>>(new Set());

  /** rows per section, hospital codes in their order, then added ones */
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
    this.asking.set(null);
    this.confirmed.set(new Set());
    this.error.set(null);
    // 404 means the order has no coding so there is nothing to show
    this.loading = this.api.coding(id).subscribe({ next: (c) => this.coding.set(c), error: () => this.coding.set(null) });
  }

  /** questions that ask about the part, without server info everything counts as asked */
  protected scopeOf(target: CodingTarget): string[] | null {
    const scope = this.coding()?.scope;
    return scope ? (scope[target] ?? []) : null;
  }

  protected inScope(target: CodingTarget): boolean {
    const ids = this.scopeOf(target);
    return ids === null || ids.length > 0;
  }

  /**
   * outside the scope normacase asks before the first edit of a part, not afterwards
   * this is no lock, after change anyway it goes on without asking again
   */
  private guard(target: CodingTarget, run: () => void): void {
    if (this.inScope(target) || this.confirmed().has(target)) {
      this.asking.set(null);
      run();
      return;
    }
    this.editing.set(null);
    this.asking.set({ target, run });
    queueMicrotask(() => document.getElementById(`coding-ask-${target.toLowerCase()}`)?.focus());
  }

  protected confirmOutside(): void {
    const a = this.asking();
    if (!a) return;
    this.confirmed.set(new Set([...this.confirmed(), a.target]));
    this.asking.set(null);
    a.run();
  }

  protected cancelOutside(): void {
    this.asking.set(null);
  }

  protected startReplace(target: CodingTarget, fromCode: string): void {
    this.guard(target, () => this.open({ target, fromCode }));
  }

  protected startAdd(target: CodingTarget): void {
    this.guard(target, () => this.open({ target, fromCode: null }));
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

  /** secondary diagnosis becomes main diagnosis and the other way round, both replacements in one step */
  protected promote(code: string): void {
    const c = this.coding();
    if (!c) return;
    // a swap is a change of the main diagnosis, the server counts it the same way
    this.guard('MAIN_DIAGNOSIS', () => this.save([...this.changes(), ...swap(c.hospital.mainDiagnosis, code)]));
  }

  /** swap only while neither the main diagnosis nor this secondary diagnosis is changed */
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
    this.guard(target, () => this.save([...this.changes(), { kind: 'REMOVE', target, fromCode, toCode: null }]));
  }

  /** a swap consists of two replacements, undo on one row reverts both */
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

  /** part of a swap, then the table shows swapped instead of replaced */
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

/** decimal text with a dot in german notation, thousands separators only for amounts, no floating point */
function germanDecimalText(value: string, thousands = false): string {
  const [int, frac] = value.split('.');
  const grouped = thousands ? int.replace(/\B(?=(\d{3})+(?!\d))/g, '.') : int;
  return frac === undefined ? grouped : `${grouped},${frac}`;
}
