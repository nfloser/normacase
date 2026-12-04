import { Component, computed, input, output } from '@angular/core';
import { de } from '../de';
import { SESSION_ONLY_FILTERS, type ColumnId } from './case-view';
import { Clause, FIELD_KIND, Join, OPERATORS, QUERY_FIELDS, QueryField, QueryOp, MAX_CLAUSES, MAX_VALUE, activeCount, complete, newClause } from './query';

/**
 * Abfrage-Editor über der Fallliste: Zeilen aus Und/Oder, Klammer, Feld, Operator und Wert. Jede Änderung wirkt
 * sofort auf die Liste; gespeichert wird erst mit „Als Abfrage speichern“.
 */
@Component({
  selector: 'nc-query-editor',
  templateUrl: './query-editor.html',
})
export class QueryEditor {
  readonly clauses = input.required<readonly Clause[]>();
  /** Bezeichnung je Feld (Spaltennamen der Liste, Arbeitsliste). */
  readonly labels = input.required<Readonly<Record<QueryField, string>>>();
  /** Auswahlwerte je Feld aus den geladenen Vorgängen, für „ist“ und „ist nicht“. */
  readonly options = input<Partial<Record<QueryField, readonly string[]>>>({});
  readonly changed = output<Clause[]>();
  readonly closed = output<void>();

  protected readonly t = de.wb.queryEditor;
  protected readonly fields = QUERY_FIELDS;
  protected readonly max = MAX_CLAUSES;
  protected readonly maxValue = MAX_VALUE;
  protected readonly active = computed(() => activeCount(this.clauses()));
  protected readonly sessionOnly = computed(() => this.clauses().some((c) => SESSION_ONLY_FILTERS.has(c.field as ColumnId)));

  protected ops(c: Clause): readonly QueryOp[] {
    return OPERATORS[FIELD_KIND[c.field]];
  }

  protected kind(c: Clause): string {
    return FIELD_KIND[c.field];
  }

  protected complete(c: Clause): boolean {
    return complete(c);
  }

  /** Auswahlliste statt Freitext, wenn für „ist“/„ist nicht“ bekannte Werte vorliegen. */
  protected choices(c: Clause): readonly string[] | null {
    if (FIELD_KIND[c.field] !== 'text' || c.op === 'contains') return null;
    const list = this.options()[c.field];
    return list?.length ? list : null;
  }

  protected add(): void {
    if (this.clauses().length >= MAX_CLAUSES) return;
    this.changed.emit([...this.clauses(), newClause()]);
    queueMicrotask(() => document.getElementById(`qe-field-${this.clauses().length - 1}`)?.focus());
  }

  protected remove(i: number): void {
    const next = this.clauses().filter((_, j) => j !== i);
    // Die neue erste Zeile kann nicht mit einer vorigen geklammert sein.
    this.changed.emit(next.map((c, j) => (j === 0 && c.grouped ? { ...c, grouped: false } : c)));
  }

  protected clear(): void {
    this.changed.emit([]);
  }

  protected setField(i: number, field: QueryField): void {
    this.update(i, { ...newClause(field), join: this.clauses()[i].join, grouped: this.clauses()[i].grouped });
  }

  protected setOp(i: number, op: QueryOp): void {
    const c = this.clauses()[i];
    // Beim Wechsel zwischen Datum und „in den nächsten N Tagen“ passt der alte Wert nicht mehr.
    const reset = (c.op === 'next') !== (op === 'next');
    this.update(i, { ...c, op, value: reset ? '' : c.value, value2: op === 'between' ? c.value2 : '' });
  }

  protected setJoin(i: number, join: Join): void {
    this.update(i, { ...this.clauses()[i], join });
  }

  protected setGrouped(i: number, grouped: boolean): void {
    this.update(i, { ...this.clauses()[i], grouped: grouped && i > 0 });
  }

  protected setValue(i: number, value: string, second = false): void {
    const v = value.slice(0, MAX_VALUE);
    this.update(i, second ? { ...this.clauses()[i], value2: v } : { ...this.clauses()[i], value: v });
  }

  private update(i: number, clause: Clause): void {
    this.changed.emit(this.clauses().map((c, j) => (j === i ? clause : c)));
  }

  /** Beginnt hier eine Klammer (die nächste Zeile gehört dazu, diese nicht zur vorigen)? */
  protected opens(i: number): boolean {
    const list = this.clauses();
    return !list[i].grouped && !!list[i + 1]?.grouped;
  }

  protected inGroup(i: number): boolean {
    return this.clauses()[i].grouped || this.opens(i);
  }
}
