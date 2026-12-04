import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Subject, Subscription, debounceTime } from 'rxjs';
import { de, label } from '../de';
import { AnswerRequest, DocumentMeta, Statement, StatementEvidence, StatementIssue, WorkbenchApi } from './api';

type SaveState = 'idle' | 'saving' | 'saved' | 'failed';

interface Draft {
  finding: string | null;
  statement: string;
  evidence: StatementEvidence[];
}

/** Abstand, nach dem eine Änderung am Text gespeichert wird; Ergebnis und Belege speichern sofort. */
const TEXT_DELAY_MS = 700;

/**
 * Stellungnahme je Frage des Auftrags. Was der Gutachter eingibt, steht lokal im Entwurf und wird je Frage gespeichert;
 * der Server antwortet mit dem neuen Stand der Vollständigkeit. Offene Punkte springen zum Feld. Die Prüfung sagt nur,
 * was fehlt oder nicht zusammenpasst; sie bewertet keinen Text.
 */
@Component({
  selector: 'nc-statement',
  templateUrl: './statement.html',
})
export class StatementView {
  readonly processId = input.required<string>();
  readonly documents = input.required<readonly DocumentMeta[]>();
  /** Dokument und Blatt, die gerade im Leser stehen. */
  readonly position = input<{ documentId: string; page: number } | null>(null);
  /** Bearbeitungszustand des Vorgangs; ändert er sich (abgeschlossen, zurückgewiesen), wird neu geladen. */
  readonly state = input<string>('');
  /** Steigt, wenn sich außerhalb etwas geändert hat, das die Prüfung betrifft (Kodiervergleich). */
  readonly recheck = input(0);
  readonly openEvidence = output<StatementEvidence>();
  /** Stand für den nächsten Schritt in der Fallakte. */
  readonly status = output<{ complete: boolean; blocking: number }>();

  protected readonly t = de.statement;
  private readonly api = inject(WorkbenchApi);
  private loading?: Subscription;
  private checking?: Subscription;
  private readonly saves = new Map<string, Subscription>();
  private readonly textChanges = new Subject<string>();
  /** Fragen mit Textänderungen, die noch nicht gespeichert sind. */
  private readonly pending = new Set<string>();

  protected readonly statement = signal<Statement | null>(null);
  protected readonly failed = signal(false);
  protected readonly drafts = signal<Record<string, Draft>>({});
  protected readonly saveState = signal<Record<string, SaveState>>({});

  private readonly titles = computed(() => new Map(this.documents().map((d) => [d.id, d.title])));
  protected readonly editable = computed(() => this.statement()?.editable ?? false);
  protected readonly blocking = computed(() => this.issues().filter((i) => i.severity === 'BLOCKING'));
  protected readonly hints = computed(() => this.issues().filter((i) => i.severity === 'HINT'));
  private readonly issues = computed(() => this.statement()?.issues ?? []);

  /** Punkte je Frage, damit sie auch am Feld stehen. */
  protected readonly issuesByQuestion = computed(() => {
    const out: Record<string, StatementIssue[]> = {};
    for (const i of this.issues()) {
      if (!i.questionId) continue;
      (out[i.questionId] ??= []).push(i);
    }
    return out;
  });

  constructor() {
    effect(() => {
      const id = this.processId();
      this.state();
      untracked(() => this.load(id));
    });
    effect(() => {
      if (this.recheck() > 0) untracked(() => this.refreshCheck());
    });
    const sub = this.textChanges.pipe(debounceTime(TEXT_DELAY_MS)).subscribe(() => this.flush());
    inject(DestroyRef).onDestroy(() => {
      sub.unsubscribe();
      this.loading?.unsubscribe();
      this.checking?.unsubscribe();
      this.saves.forEach((s) => s.unsubscribe());
    });
  }

  private load(id: string): void {
    this.loading?.unsubscribe();
    this.saves.forEach((s) => s.unsubscribe());
    this.saves.clear();
    this.pending.clear();
    this.statement.set(null);
    this.failed.set(false);
    this.saveState.set({});
    this.loading = this.api.statement(id).subscribe({
      next: (s) => {
        this.drafts.set(Object.fromEntries(s.questions.map((q) => [q.id, {
          finding: q.answer?.finding ?? null, statement: q.answer?.statement ?? '', evidence: [...(q.answer?.evidence ?? [])],
        }])));
        this.apply(s);
      },
      error: () => this.failed.set(true),
    });
  }

  /** Holt nur den neuen Stand der Prüfung; Entwürfe bleiben, wie sie sind. */
  private refreshCheck(): void {
    // Läuft das erste Laden noch, bringt es den aktuellen Stand ohnehin mit.
    if (!this.statement()) return;
    this.checking?.unsubscribe();
    this.checking = this.api.statement(this.processId()).subscribe({ next: (s) => this.apply(s) });
  }

  private apply(s: Statement): void {
    this.statement.set(s);
    this.status.emit({ complete: s.complete, blocking: s.blocking });
  }

  protected draft(questionId: string): Draft {
    return this.drafts()[questionId] ?? { finding: null, statement: '', evidence: [] };
  }

  private update(questionId: string, change: Partial<Draft>): void {
    this.drafts.update((d) => ({ ...d, [questionId]: { ...this.draft(questionId), ...change } }));
  }

  protected chooseFinding(questionId: string, finding: string): void {
    this.update(questionId, { finding });
    this.save(questionId);
  }

  protected editText(questionId: string, value: string): void {
    this.update(questionId, { statement: value });
    this.saveState.update((s) => ({ ...s, [questionId]: 'saving' }));
    this.pending.add(questionId);
    this.textChanges.next(questionId);
  }

  /** Beim Verlassen des Felds sofort speichern statt auf die Pause zu warten. */
  protected flush(questionId?: string): void {
    const ids = questionId ? (this.pending.has(questionId) ? [questionId] : []) : [...this.pending];
    for (const q of ids) {
      this.pending.delete(q);
      this.save(q);
    }
  }

  protected addEvidence(questionId: string): void {
    const p = this.position();
    if (!p) return;
    const evidence = this.draft(questionId).evidence;
    if (evidence.some((e) => e.documentId === p.documentId && e.page === p.page)) return;
    this.update(questionId, { evidence: [...evidence, { documentId: p.documentId, page: p.page }] });
    this.save(questionId);
  }

  protected removeEvidence(questionId: string, index: number): void {
    this.update(questionId, { evidence: this.draft(questionId).evidence.filter((_, i) => i !== index) });
    this.save(questionId);
  }

  /** Speichert den Entwurf einer Frage. Eine laufende Speicherung derselben Frage wird abgelöst. */
  protected save(questionId: string): void {
    if (!this.editable()) return;
    const d = this.draft(questionId);
    const body: AnswerRequest = { finding: d.finding, statement: d.statement, evidence: d.evidence };
    this.pending.delete(questionId);
    this.saves.get(questionId)?.unsubscribe();
    this.saveState.update((s) => ({ ...s, [questionId]: 'saving' }));
    this.saves.set(questionId, this.api.saveAnswer(this.processId(), questionId, body).subscribe({
      next: (s) => {
        this.saves.delete(questionId);
        this.saveState.update((st) => ({ ...st, [questionId]: 'saved' }));
        this.apply(s);
      },
      error: () => {
        this.saves.delete(questionId);
        this.saveState.update((st) => ({ ...st, [questionId]: 'failed' }));
      },
    }));
  }

  /** Springt zum Feld eines offenen Punkts. */
  protected focus(issue: StatementIssue): void {
    if (!issue.questionId) return;
    const el = document.getElementById(fieldId(issue.questionId, issue.field ?? 'FINDING'));
    el?.scrollIntoView?.({ block: 'center' });
    el?.focus();
  }

  protected readonly fieldId = fieldId;

  protected questionLabel(id: string): string {
    return this.t.question.replace('{0}', id);
  }

  /** Bereich der Kodierung, nach dem eine Frage fragt (Prüfumfang). */
  protected scopeText(target: string): string {
    return label(de.coding.sections, target, target);
  }

  protected topicLabel(topic: string): string {
    return label(this.statement()?.topics ?? {}, topic, topic);
  }

  protected issueText(issue: StatementIssue): string {
    const values = issue.values.map((v) => this.valueText(v)).join(', ');
    return label(this.t.issues, issue.code, issue.code).replace('{0}', values);
  }

  /** Werte sind Dokumentklassen, Dokument-IDs oder Bereiche der Kodierung; angezeigt werden Bezeichnung bzw. Titel. */
  private valueText(value: string): string {
    const classes = this.statement()?.documentClasses ?? {};
    if (Object.hasOwn(classes, value)) return classes[value];
    if (Object.hasOwn(de.coding.sections, value)) return de.coding.sections[value];
    return this.titles().get(value) ?? value;
  }

  protected evidenceText(e: StatementEvidence): string {
    return `${this.titles().get(e.documentId) ?? e.documentId} · ${this.t.page.replace('{0}', String(e.page))}`;
  }

  protected positionText(): string {
    const p = this.position();
    if (!p) return this.t.noPosition;
    return this.t.position.replace('{0}', this.titles().get(p.documentId) ?? p.documentId).replace('{1}', String(p.page));
  }

  protected hasEvidenceAt(questionId: string): boolean {
    const p = this.position();
    return !!p && this.draft(questionId).evidence.some((e) => e.documentId === p.documentId && e.page === p.page);
  }

  protected issueAt(questionId: string, field: string): StatementIssue | undefined {
    return (this.issuesByQuestion()[questionId] ?? []).find((i) => i.field === field && i.severity === 'BLOCKING');
  }
}

function fieldId(questionId: string, field: string): string {
  return `st-${questionId}-${field.toLowerCase()}`;
}
