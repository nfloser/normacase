import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DocumentMeta, Dossier } from './api';
import { DossierView } from './dossier';

const docs: DocumentMeta[] = [
  { id: 'entlassung', title: 'Entlassungsbericht', mediaType: 'application/pdf', sha256: 'a', sizeBytes: 1, pageCount: 2, issuedOn: '2026-04-06', documentClass: 'AD010103' },
  { id: 'kopie', title: 'Entlassungsbericht (Kopie)', mediaType: 'application/pdf', sha256: 'a', sizeBytes: 1, pageCount: 2, issuedOn: '2026-04-06', documentClass: 'AD010103' },
  { id: 'kurve', title: 'Pflegekurve Station 4', mediaType: 'application/pdf', sha256: 'b', sizeBytes: 1, pageCount: 1, issuedOn: '2026-04-05', documentClass: 'VL160106' },
];

const dossier: Dossier = {
  profile: {
    id: 'public-reference.drg-akte', releaseId: 'drg-akte-2026.1', label: 'Krankenhausabrechnungsprüfung (DRG)',
    validationLevel: 'PUBLIC_REFERENCE', reviewState: 'NEEDS_DOMAIN_REVIEW',
    documentClasses: { AD010103: 'Entlassungsbericht intern', AU190102: 'Notaufnahmebericht', VL160106: 'Pflegekurve' },
    topics: { PRIMAERE_FEHLBELEGUNG: 'Primäre Fehlbelegung' },
  },
  order: {
    periodFrom: '2026-04-04', periodTo: '2026-04-06',
    questions: [{ id: '01', topic: 'PRIMAERE_FEHLBELEGUNG', text: 'Bestand die Notwendigkeit der Aufnahme?', documentClasses: ['AU190102', 'AD010103'], missingClasses: ['AU190102'] }],
    requestedDocuments: [
      { documentClass: 'AD010103', requestedOn: '2026-10-15', dueOn: '2026-10-19', state: 'LATE', documentId: 'entlassung', receivedOn: '2026-10-20' },
      { documentClass: 'AU190102', requestedOn: '2026-10-15', dueOn: '2026-10-19', state: 'MISSING', documentId: null, receivedOn: null },
    ],
  },
  counts: { QUESTION: 1, CASE: 1, OUTSIDE_PERIOD: 0, UNASSIGNED: 0, DUPLICATE: 1 },
  similarCount: 1,
  entries: [
    { documentId: 'entlassung', level: 'QUESTION', duplicateOf: null, reasons: [{ kind: 'QUESTION', value: '01' }, { kind: 'DOCUMENT_CLASS', value: 'AD010103' }, { kind: 'IN_PERIOD', value: '2026-04-06' }] },
    { documentId: 'kurve', level: 'CASE', duplicateOf: null, similarTo: 'entlassung', reasons: [{ kind: 'DOCUMENT_CLASS', value: 'VL160106' }, { kind: 'IN_PERIOD', value: '2026-04-05' }, { kind: 'SIMILAR_CONTENT', value: 'entlassung' }] },
    { documentId: 'kopie', level: 'DUPLICATE', duplicateOf: 'entlassung', reasons: [{ kind: 'SAME_CONTENT', value: 'entlassung' }] },
  ],
};

describe('DossierView', () => {
  function render(d: Dossier = dossier) {
    TestBed.configureTestingModule({ imports: [DossierView], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(DossierView);
    fixture.componentRef.setInput('processId', 'p-1');
    fixture.componentRef.setInput('documents', docs);
    const opened: string[] = [];
    fixture.componentInstance.openDocument.subscribe((t) => opened.push(t.documentId));
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).expectOne('/api/v1/processes/p-1/dossier').flush(d);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, opened };
  }

  it('zeigt Frage, fehlende Klassen, Fristen und die Dokumente zur Frage zuerst', () => {
    const { el } = render();
    expect(el.textContent).toContain('fachlich nicht freigegeben');
    expect(el.querySelector('.dossier-question')!.textContent).toContain('Primäre Fehlbelegung');
    expect(el.querySelector('.dossier-missing')!.textContent).toContain('Notaufnahmebericht');
    const states = Array.from(el.querySelectorAll('.dossier-requests .status-pill')).map((p) => p.textContent!.trim());
    expect(states).toEqual(['Nach Frist eingegangen', 'Fehlt']);
    const firstGroup = el.querySelector('.dossier-group')!;
    expect(firstGroup.getAttribute('data-level')).toBe('QUESTION');
    expect(firstGroup.querySelector('.dossier-item-reason')!.textContent).toContain('Frage 01');
    // only the group of the question is expanded
    expect(el.querySelectorAll('.dossier-item').length).toBe(1);
  });

  it('nennt fast gleiche Dokumente mit Bezug, ohne sie umzusortieren', () => {
    const { fixture, el } = render();
    expect(el.querySelector('.dossier-similar')!.textContent).toContain('1 fast gleich');
    el.querySelectorAll<HTMLButtonElement>('.dossier-group-head')[1].click();
    fixture.detectChanges();
    const kurve = Array.from(el.querySelectorAll('.dossier-item')).find((i) => i.textContent!.includes('Pflegekurve'))!;
    expect(kurve.textContent).toContain('fast gleich wie „Entlassungsbericht“');
    expect(kurve.closest('.dossier-group')!.getAttribute('data-level')).toBe('CASE');
  });

  it('filtert, öffnet Dokumente und merkt sich Gelesenes nur in der Sitzung', () => {
    const { fixture, el, opened } = render();
    const filter = el.querySelector<HTMLInputElement>('.dossier-filter')!;
    filter.value = 'kopie';
    filter.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    const items = Array.from(el.querySelectorAll<HTMLButtonElement>('.dossier-item'));
    expect(items.map((b) => b.querySelector('.dossier-item-title')!.textContent)).toEqual(['Entlassungsbericht (Kopie)']);
    expect(items[0].textContent).toContain('gleicher Inhalt wie „Entlassungsbericht“');
    items[0].click();
    fixture.detectChanges();
    expect(opened).toEqual(['kopie']);
    expect(el.querySelector('li.read')).not.toBeNull();
    expect(localStorage.length).toBe(0);
  });

  it('sucht im Text der Akte und öffnet die Fundstelle auf ihrer Seite', () => {
    const { fixture, el } = render();
    const pages: { documentId: string; page: number }[] = [];
    fixture.componentInstance.openDocument.subscribe((t) => pages.push(t));
    const input = el.querySelector<HTMLInputElement>('.dossier-search-input')!;
    input.value = 'Sauerstoff';
    input.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('.dossier-search')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    const req = TestBed.inject(HttpTestingController).expectOne((r) => r.url === '/api/v1/processes/p-1/dossier/search');
    expect(req.request.params.get('q')).toBe('Sauerstoff');
    req.flush({ searchableDocuments: 3, matchedDocuments: 1, markStart: '\u27E6', markEnd: '\u27E7',
      hits: [{ documentId: 'kurve', page: 2, snippet: 'unter \u27E6Sauerstoff\u27E7 2 l <b>' }] });
    fixture.detectChanges();
    const hit = el.querySelector<HTMLButtonElement>('.dossier-hit')!;
    expect(el.querySelector('.dossier-hits')!.textContent).toContain('1 Dokument mit Treffer · 3 von 3 durchsuchbar');
    expect(hit.querySelector('mark')!.textContent).toBe('Sauerstoff');
    expect(hit.querySelector('.dossier-snippet')!.textContent).toContain('2 l <b>');
    expect(hit.textContent).toContain('Seite 2');
    hit.click();
    expect(pages).toEqual([{ documentId: 'kurve', page: 2 }]);
    el.querySelector<HTMLButtonElement>('.dossier-search .button.ghost')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.dossier-hits')).toBeNull();
  });

  it('nennt im Folgeauftrag den Vorauftrag und zeigt auf Wunsch nur das Neue', () => {
    const followUp: Dossier = {
      ...dossier,
      order: { ...dossier.order!, orderType: { id: 'FOLGEAUFTRAG', label: 'Folgeauftrag', followUp: true },
        previousOrder: { reference: 'DRG-2026-300214-1', completedOn: '2026-10-30', documentCount: 1 } },
      entries: dossier.entries.map((e) => e.documentId === 'entlassung'
        ? { ...e, reasons: [...e.reasons, { kind: 'PREVIOUS_ORDER', value: 'DRG-2026-300214-1' }] } : e),
    };
    const { fixture, el } = render(followUp);
    const head = el.querySelector('.dossier-order-type')!.textContent!.replace(/\s+/g, ' ').trim();
    expect(head).toBe('Auftragsart: Folgeauftrag · Vorauftrag DRG-2026-300214-1, abgeschlossen am 30.10.2026 · 1 Dokument lag dort schon vor');
    const question = el.querySelector('.dossier-group[data-level=QUESTION]')!;
    expect(question.textContent).toContain('lag im Vorauftrag vor');

    const only = el.querySelector<HTMLInputElement>('.dossier-only-new input')!;
    only.click();
    fixture.detectChanges();
    expect(el.querySelector('.dossier-group[data-level=QUESTION]')!.textContent).not.toContain('Entlassungsbericht');
    expect(el.querySelector('.dossier-group[data-level=QUESTION] .count')!.textContent).toBe('0');
  });

  it('zeigt ohne Folgeauftrag weder Auftragsart-Zeile noch Umschalter', () => {
    const { el } = render();
    expect(el.querySelector('.dossier-order-type')).toBeNull();
    expect(el.querySelector('.dossier-only-new')).toBeNull();
  });
});
