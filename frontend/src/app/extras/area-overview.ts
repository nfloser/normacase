import { Component, computed, input, output } from '@angular/core';
import { de } from '../de';
import { ProcessSummary } from '../workbench/api';

/** Ein Fachbereich: Vorgänge mit demselben Auftrag (Regelwerk oder Aktenprofil). */
export interface Area {
  readonly label: string;
  /** Prüfstand des Regelwerks oder Aktenprofils, z. B. „Öffentliche Referenz“; sonst null. */
  readonly note: string | null;
  readonly processes: readonly ProcessSummary[];
}

const OPEN_QUEUES = ['documents', 'review', 'clarification', 'conflict', 'technical', 'approval'];

/** Übersicht: je Fachbereich eine Kachel mit offenen Vorgängen je Arbeitsliste. */
@Component({
  selector: 'nc-area-overview',
  template: `
    @if (tiles().length) {
      <ul class="area-grid">
        @for (a of tiles(); track a.label) {
          <li class="tool-card area-tile">
            <button type="button" class="area-head" (click)="openArea.emit({ area: a.label, queue: null })">
              <span class="area-title">{{ a.label }}</span>
              <span class="area-open"><strong>{{ a.open }}</strong> {{ x.open }}</span>
            </button>
            @if (a.note) { <span class="badge">{{ a.note }}</span> }
            <ul class="area-queues">
              @for (q of a.queues; track q.queue) {
                <li><button type="button" class="link" (click)="openArea.emit({ area: a.label, queue: q.queue })">
                  <span class="nav-dot" [attr.data-queue]="q.queue" aria-hidden="true"></span>
                  <span>{{ queueLabel(q.queue) }}</span><span class="num">{{ q.count }}</span></button></li>
              }
            </ul>
            @if (a.done) { <p class="muted small">{{ x.done(a.done) }}</p> }
          </li>
        }
      </ul>
    } @else {
      <p class="muted">{{ x.empty }}</p>
    }
  `,
})
export class AreaOverview {
  readonly areas = input.required<readonly Area[]>();
  readonly openArea = output<{ area: string; queue: string | null }>();
  protected readonly x = de.overview;

  protected readonly tiles = computed(() =>
    this.areas().map((a) => {
      const queues = OPEN_QUEUES.map((queue) => ({ queue, count: a.processes.filter((p) => p.queue === queue).length }))
        .filter((q) => q.count > 0);
      return {
        label: a.label,
        note: a.note,
        queues,
        open: queues.reduce((n, q) => n + q.count, 0),
        done: a.processes.filter((p) => p.queue === 'done').length,
      };
    }).sort((l, r) => r.open - l.open || l.label.localeCompare(r.label, 'de-DE')));

  protected queueLabel(q: string): string {
    return de.queues[q] ?? q;
  }
}
