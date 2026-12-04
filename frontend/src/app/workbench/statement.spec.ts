import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { DocumentMeta, Statement } from './api';
import { StatementView } from './statement';

const docs: DocumentMeta[] = [
  { id: 'entlassung', title: 'Entlassungsbericht', mediaType: 'application/pdf', sha256: 'a', sizeBytes: 1, pageCount: 3, documentClass: 'AD010103' },
];

const base = (over: Partial<Statement> = {}): Statement => ({
  editable: true, complete: false, blocking: 2, profileReviewState: 'NEEDS_DOMAIN_REVIEW',
  documentClasses: { AD010103: 'Entlassungsbericht intern', AU190102: 'Notaufnahmebericht' },
  topics: { PRIMAERE_FEHLBELEGUNG: 'Primäre Fehlbelegung' },
  findings: [
    { id: 'BESTAETIGT', label: 'Angaben des Krankenhauses bestätigt', requiresEvidence: true, onlyWhenDocumentsMissing: false },
    { id: 'NICHT_BEURTEILBAR', label: 'Nicht beurteilbar, Unterlagen fehlen', requiresEvidence: false, onlyWhenDocumentsMissing: true },
  ],
  questions: [{ id: '01', topic: 'PRIMAERE_FEHLBELEGUNG', text: 'War die Aufnahme notwendig?', missingClasses: ['AU190102'], answer: null }],
  issues: [
    { questionId: '01', code: 'FINDING_MISSING', severity: 'BLOCKING', field: 'FINDING', values: [] },
    { questionId: '01', code: 'STATEMENT_MISSING', severity: 'BLOCKING', field: 'STATEMENT', values: [] },
    { questionId: null, code: 'REQUESTED_DOCUMENTS_MISSING', severity: 'HINT', field: null, values: ['AU190102'] },
  ],
  ...over,
});

describe('StatementView', () => {
  afterEach(() => vi.useRealTimers());

  function render(statement: Statement = base()) {
    TestBed.configureTestingModule({ imports: [StatementView], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(StatementView);
    fixture.componentRef.setInput('processId', 'p-1');
    fixture.componentRef.setInput('documents', docs);
    const status: { complete: boolean; blocking: number }[] = [];
    fixture.componentInstance.status.subscribe((s) => status.push(s));
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/processes/p-1/statement').flush(statement);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, http, status };
  }

  it('zeigt offene Angaben mit Frage und Hinweise mit Klartext statt Codes', () => {
    const { el, status } = render();
    expect(el.querySelector('.statement-status')!.textContent).toContain('2 Angaben offen');
    const issues = Array.from(el.querySelectorAll('.statement-issues li')).map((li) => li.textContent!.replace(/\s+/g, ' ').trim());
    expect(issues).toEqual([
      'Frage 01 Ergebnis fehlt',
      'Frage 01 Stellungnahme fehlt',
      'Vorgang Angeforderte Unterlagen fehlen: Notaufnahmebericht',
    ]);
    expect(el.textContent).not.toContain('FINDING_MISSING');
    expect(el.querySelector('.statement-question h3')!.textContent).toContain('Primäre Fehlbelegung');
    expect(status).toEqual([{ complete: false, blocking: 2 }]);
  });

  it('springt aus der Liste zum Feld', () => {
    const { el } = render();
    el.querySelectorAll<HTMLButtonElement>('.statement-issues .link')[1].click();
    expect(document.activeElement?.id).toBe('st-01-statement');
  });

  it('speichert das Ergebnis sofort und übernimmt den neuen Stand', () => {
    const { fixture, el, http, status } = render();
    el.querySelector<HTMLInputElement>('input[value="NICHT_BEURTEILBAR"]')!.dispatchEvent(new Event('change'));
    const req = http.expectOne('/api/v1/processes/p-1/statement/questions/01');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ finding: 'NICHT_BEURTEILBAR', statement: '', evidence: [] });
    req.flush(base({ blocking: 1, issues: [{ questionId: '01', code: 'STATEMENT_MISSING', severity: 'BLOCKING', field: 'STATEMENT', values: [] }] }));
    fixture.detectChanges();
    expect(el.querySelector('.statement-status')!.textContent).toContain('1 Angabe offen');
    expect(el.querySelector('.statement-save')!.textContent).toContain('Gespeichert');
    expect(status.at(-1)).toEqual({ complete: false, blocking: 1 });
  });

  it('speichert Text nach einer Pause und beim Verlassen des Felds', () => {
    vi.useFakeTimers();
    const { el, http } = render();
    const text = el.querySelector<HTMLTextAreaElement>('#st-01-statement')!;
    text.value = 'Laut Notaufnahme';
    text.dispatchEvent(new Event('input'));
    text.value = 'Laut Notaufnahmebericht notwendig.';
    text.dispatchEvent(new Event('input'));
    http.expectNone('/api/v1/processes/p-1/statement/questions/01');
    vi.advanceTimersByTime(800);
    const req = http.expectOne('/api/v1/processes/p-1/statement/questions/01');
    expect(req.request.body.statement).toBe('Laut Notaufnahmebericht notwendig.');
    req.flush(base());
    text.value = 'Geändert';
    text.dispatchEvent(new Event('input'));
    text.dispatchEvent(new Event('blur'));
    expect(http.expectOne('/api/v1/processes/p-1/statement/questions/01').request.body.statement).toBe('Geändert');
    vi.advanceTimersByTime(800);
    http.expectNone('/api/v1/processes/p-1/statement/questions/01');
  });

  it('übernimmt das Blatt aus dem Leser als Beleg und nicht doppelt', () => {
    const { fixture, el, http } = render();
    const add = () => el.querySelector<HTMLButtonElement>('#st-01-evidence')!;
    expect(add().disabled).toBe(true);
    fixture.componentRef.setInput('position', { documentId: 'entlassung', page: 2 });
    fixture.detectChanges();
    expect(el.textContent).toContain('Entlassungsbericht, Blatt 2');
    add().click();
    const req = http.expectOne('/api/v1/processes/p-1/statement/questions/01');
    expect(req.request.body.evidence).toEqual([{ documentId: 'entlassung', page: 2 }]);
    req.flush(base());
    fixture.detectChanges();
    expect(el.querySelector('.statement-evidence-list')!.textContent).toContain('Entlassungsbericht · Blatt 2');
    expect(add().disabled).toBe(true);
  });

  it('lädt neu, wenn sich der Zustand des Vorgangs ändert', () => {
    const { fixture, el, http } = render();
    fixture.componentRef.setInput('state', 'AWAITING_APPROVAL');
    fixture.detectChanges();
    http.expectOne('/api/v1/processes/p-1/statement').flush(base({ editable: false }));
    fixture.detectChanges();
    expect(el.textContent).toContain('kann nicht geändert werden');
  });

  it('prüft nach einer Änderung am Kodiervergleich neu und behält den Entwurf', () => {
    const { fixture, el, http } = render();
    const text = el.querySelector<HTMLTextAreaElement>('#st-01-statement')!;
    text.value = 'Noch nicht gespeichert';
    text.dispatchEvent(new Event('input'));
    fixture.componentRef.setInput('recheck', 1);
    fixture.detectChanges();
    http.expectOne('/api/v1/processes/p-1/statement').flush(base({ issues: [
      { questionId: '01', code: 'CODING_CHANGED_BUT_AGREED', severity: 'HINT', field: 'FINDING', values: ['1'] },
    ], blocking: 0, complete: true }));
    fixture.detectChanges();
    expect(el.querySelector('.statement-issues')!.textContent).toContain('Kodierung wurde aber geändert');
    expect(el.querySelector<HTMLTextAreaElement>('#st-01-statement')!.value).toBe('Noch nicht gespeichert');
  });

  it('nennt den Prüfumfang an der Frage und Änderungen außerhalb mit Bereich statt Code', () => {
    const { el } = render(base({
      questions: [{ id: '02', topic: 'KODIERPRUEFUNG', text: 'Ist die Hauptdiagnose korrekt kodiert?', codingScope: ['MAIN_DIAGNOSIS'], missingClasses: [], answer: null }],
      issues: [{ questionId: null, code: 'CODING_CHANGED_OUTSIDE_SCOPE', severity: 'HINT', field: null, values: ['SECONDARY_DIAGNOSIS'] }],
    }));
    expect(el.querySelector('.statement-scope')!.textContent!.replace(/\s+/g, ' ').trim()).toBe('Prüfumfang: Hauptdiagnose');
    expect(el.querySelector('.statement-issues')!.textContent).toContain('Geändert, obwohl keine Frage danach fragt: Nebendiagnosen');
    expect(el.querySelector('.statement-issues')!.textContent).not.toContain('SECONDARY_DIAGNOSIS');
  });

  it('sperrt die Eingabe während der Freigabe', () => {
    const { el } = render(base({ editable: false }));
    expect(el.textContent).toContain('kann nicht geändert werden');
    expect(el.querySelector<HTMLFieldSetElement>('.statement-findings')!.disabled).toBe(true);
    expect(el.querySelector<HTMLTextAreaElement>('.statement-text')!.readOnly).toBe(true);
    expect(el.querySelector('#st-01-evidence')).toBeNull();
  });
});
