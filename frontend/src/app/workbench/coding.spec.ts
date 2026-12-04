import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CodingComparison } from './api';
import { CodingView } from './coding';

const grouped = (drg: string, label: string, weight: string, amount: string) =>
  ({ status: 'GROUPED' as const, drg, label, relativeWeight: weight, amount });

const base = (over: Partial<CodingComparison> = {}): CodingComparison => ({
  editable: true,
  grouper: { available: true, id: 'synthetic.grouper-stub', releaseId: 'grouper-stub-2026.1', label: 'Synthetischer Grouper', validationLevel: 'SYNTHETIC', currency: 'EUR' },
  hospital: { billedDrg: 'SYN-I11', mainDiagnosis: 'M16.1', secondaryDiagnoses: ['N39.0', 'T84.5'], procedures: ['5-820.00'],
    grouping: grouped('SYN-I11', 'Hüftgelenkersatz mit schwerer Komplikation', '2.450', '9800.00') },
  assessor: { mainDiagnosis: 'M16.1', secondaryDiagnoses: ['N39.0', 'T84.5'], procedures: ['5-820.00'],
    grouping: grouped('SYN-I11', 'Hüftgelenkersatz mit schwerer Komplikation', '2.450', '9800.00') },
  changes: [],
  impact: { drgChanged: false, relativeWeightDelta: '0.000', amountDelta: '0.00' },
  ...over,
});

const removed = base({
  changes: [{ kind: 'REMOVE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'T84.5', toCode: null }],
  assessor: { mainDiagnosis: 'M16.1', secondaryDiagnoses: ['N39.0'], procedures: ['5-820.00'],
    grouping: grouped('SYN-I12', 'Hüftgelenkersatz mit Komplikation', '1.980', '7920.00') },
  impact: { drgChanged: true, relativeWeightDelta: '-0.470', amountDelta: '-1880.00' },
});

describe('CodingView', () => {
  function render(coding: CodingComparison | null = base()) {
    TestBed.configureTestingModule({ imports: [CodingView], providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(CodingView);
    fixture.componentRef.setInput('processId', 'p-1');
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    const req = http.expectOne('/api/v1/processes/p-1/coding');
    if (coding) req.flush(coding);
    else req.flush({ type: 'x' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement, http };
  }

  const text = (el: Element | null) => el!.textContent!.replace(/\s+/g, ' ').trim();

  it('zeigt nichts, wenn der Auftrag keine Kodierung mitbringt', () => {
    const { el } = render(null);
    expect(el.querySelector('.coding')).toBeNull();
  });

  it('stellt Krankenhaus und MD mit Auswirkung in deutscher Schreibweise gegenüber und nennt den Stub', () => {
    const { fixture, el, http } = render();
    expect(text(el.querySelector('.coding-head'))).toContain('Synthetischer Grouper, erfundene Werte');
    expect(text(el.querySelector('.coding-side[data-side=hospital]'))).toContain('Relativgewicht 2,450 · 9.800,00 €');
    expect(text(el.querySelector('.coding-side[data-side=hospital]'))).toContain('abgerechnet SYN-I11');
    expect(text(el.querySelector('.coding-delta'))).toBe('Keine Auswirkung');

    const row = Array.from(el.querySelectorAll('tbody[data-target=SECONDARY_DIAGNOSIS] tr')).find((r) => r.textContent!.includes('T84.5'))!;
    Array.from(row.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Streichen')!.click();
    const req = http.expectOne('/api/v1/processes/p-1/coding/changes');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ changes: [{ kind: 'REMOVE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'T84.5', toCode: null }] });
    req.flush(removed);
    fixture.detectChanges();
    expect(text(el.querySelector('.coding-side[data-side=assessor]'))).toContain('SYN-I12');
    expect(text(el.querySelector('.coding-delta strong'))).toBe('−1.880,00 €');
    expect(text(el.querySelector('.coding-delta span'))).toBe('−0,470');
    const struck = el.querySelector('tbody[data-target=SECONDARY_DIAGNOSIS] tr[data-kind=REMOVE]')!;
    expect(text(struck)).toContain('gestrichen');
    expect(struck.querySelector('.coding-removed')!.textContent).toBe('T84.5');
  });

  it('trennt Ersetzen und Hinzufügen und hängt an die bestehenden Änderungen an', () => {
    const { fixture, el, http } = render(removed);
    // Hauptdiagnose: nur Ersetzen, kein Streichen.
    const main = el.querySelector('tbody[data-target=MAIN_DIAGNOSIS] tr')!;
    expect(Array.from(main.querySelectorAll('button')).map((b) => b.textContent)).toEqual(['Ersetzen']);
    (main.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#coding-main_diagnosis-M16\\.1')!;
    input.value = ' m16.9 ';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('.coding-editor')!.dispatchEvent(new Event('submit'));
    expect(http.expectOne('/api/v1/processes/p-1/coding/changes').request.body.changes).toEqual([
      { kind: 'REMOVE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'T84.5', toCode: null },
      { kind: 'REPLACE', target: 'MAIN_DIAGNOSIS', fromCode: 'M16.1', toCode: 'M16.9' },
    ]);
  });

  it('tauscht Haupt- und Nebendiagnose in einem Schritt und nimmt den Tausch ganz zurück', () => {
    const { fixture, el, http } = render();
    const n39 = Array.from(el.querySelectorAll('tbody[data-target=SECONDARY_DIAGNOSIS] tr')).find((r) => r.textContent!.includes('N39.0'))!;
    Array.from(n39.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Als Hauptdiagnose')!.click();
    const swap = [
      { kind: 'REPLACE', target: 'MAIN_DIAGNOSIS', fromCode: 'M16.1', toCode: 'N39.0' },
      { kind: 'REPLACE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'N39.0', toCode: 'M16.1' },
    ] as const;
    expect(http.expectOne('/api/v1/processes/p-1/coding/changes').request.body.changes).toEqual(swap);
    // Ersetzen der Hauptdiagnose durch eine vorhandene Nebendiagnose ergibt denselben Tausch.
    const main = el.querySelector('tbody[data-target=MAIN_DIAGNOSIS] tr')!;
    (main.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#coding-main_diagnosis-M16\\.1')!;
    input.value = 'n39.0';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('.coding-editor')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/v1/processes/p-1/coding/changes');
    expect(req.request.body.changes).toEqual(swap);
    req.flush(base({ changes: [...swap], assessor: { mainDiagnosis: 'N39.0', secondaryDiagnoses: ['M16.1', 'T84.5'], procedures: ['5-820.00'],
      grouping: { status: 'UNKNOWN', drg: null, label: null, relativeWeight: null, amount: null } }, impact: null }));
    fixture.detectChanges();
    expect(Array.from(el.querySelectorAll('.coding-tag')).map((t) => t.textContent)).toEqual(['getauscht', 'getauscht']);
    // Kein zweiter Tausch, solange die Hauptdiagnose geändert ist.
    expect(Array.from(el.querySelectorAll('.coding-table button')).map((b) => b.textContent)).not.toContain('Als Hauptdiagnose');
    el.querySelector<HTMLButtonElement>('tbody[data-target=SECONDARY_DIAGNOSIS] tr[data-kind=REPLACE] button')!.click();
    expect(http.expectOne('/api/v1/processes/p-1/coding/changes').request.body.changes).toEqual([]);
  });

  it('zeigt die Meldung des Servers, wenn eine Änderung nicht passt, und behält den Stand', () => {
    const { fixture, el, http } = render();
    Array.from(el.querySelectorAll<HTMLButtonElement>('tbody[data-target=PROCEDURE] button')).find((b) => b.textContent!.includes('Hinzufügen'))!.click();
    fixture.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#coding-procedure-new')!;
    input.value = '5-820.00';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('.coding-editor')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/v1/processes/p-1/coding/changes')
      .flush({ detail: 'Änderung 1: Neuer Kode ist schon vorhanden.' }, { status: 422, statusText: 'x' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')!.textContent).toContain('schon vorhanden');
    expect(el.querySelector('.coding-editor')).not.toBeNull();
    expect(text(el.querySelector('.coding-delta'))).toBe('Keine Auswirkung');
  });

  it('sagt „nicht gruppierbar“, ohne einen Betrag zu schätzen, und sperrt während der Freigabe', () => {
    const { el } = render(base({
      editable: false,
      assessor: { mainDiagnosis: 'M16.1', secondaryDiagnoses: ['N39.0', 'R50.88'], procedures: ['5-820.00'],
        grouping: { status: 'UNKNOWN', drg: null, label: null, relativeWeight: null, amount: null } },
      changes: [{ kind: 'ADD', target: 'SECONDARY_DIAGNOSIS', fromCode: null, toCode: 'R50.88' }],
      impact: null,
    }));
    expect(text(el.querySelector('.coding-side[data-side=assessor]'))).toContain('Nicht gruppierbar');
    expect(el.querySelector('.coding-delta')).toBeNull();
    const added = el.querySelector('tbody[data-target=SECONDARY_DIAGNOSIS] tr[data-kind=ADD]')!;
    expect(text(added.querySelector('td:nth-child(3) .mono'))).toBe('R50.88');
    expect(text(added.querySelector('.coding-tag'))).toBe('hinzugefügt');
    expect(el.querySelectorAll('.coding-table button').length).toBe(0);
  });

  it('zeigt den Prüfumfang vorab und fragt vor einer Änderung außerhalb nach, statt sie zu sperren', () => {
    const { fixture, el, http } = render(base({ scope: { MAIN_DIAGNOSIS: ['02'], SECONDARY_DIAGNOSIS: [], PROCEDURE: [] }, outsideScope: [] }));
    expect(text(el.querySelector('tbody[data-target=MAIN_DIAGNOSIS] .coding-scope'))).toBe('Frage 02');
    expect(el.querySelector('tbody[data-target=MAIN_DIAGNOSIS] .coding-scope')!.getAttribute('data-in')).toBe('true');
    expect(text(el.querySelector('tbody[data-target=PROCEDURE] .coding-scope'))).toBe('nicht beauftragt');

    const row = Array.from(el.querySelectorAll('tbody[data-target=SECONDARY_DIAGNOSIS] tr')).find((r) => r.textContent!.includes('T84.5'))!;
    Array.from(row.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Streichen')!.click();
    fixture.detectChanges();
    http.expectNone('/api/v1/processes/p-1/coding/changes');
    const ask = el.querySelector('tbody[data-target=SECONDARY_DIAGNOSIS] .coding-ask')!;
    expect(text(ask)).toContain('Zu Nebendiagnosen liegt keine Frage vor. Trotzdem ändern?');

    // Abbrechen lässt alles, wie es war.
    Array.from(ask.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Abbrechen')!.click();
    fixture.detectChanges();
    expect(el.querySelector('.coding-ask')).toBeNull();

    Array.from(row.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Streichen')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('#coding-ask-secondary_diagnosis')!.click();
    const req = http.expectOne('/api/v1/processes/p-1/coding/changes');
    expect(req.request.body.changes[0]).toEqual({ kind: 'REMOVE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'T84.5', toCode: null });
    req.flush({ ...removed, scope: { MAIN_DIAGNOSIS: ['02'], SECONDARY_DIAGNOSIS: [], PROCEDURE: [] }, outsideScope: ['SECONDARY_DIAGNOSIS'] });
    fixture.detectChanges();

    // Einmal bestätigt, fragt derselbe Bereich nicht erneut.
    Array.from(el.querySelectorAll<HTMLButtonElement>('tbody[data-target=SECONDARY_DIAGNOSIS] button')).find((b) => b.textContent!.includes('Hinzufügen'))!.click();
    fixture.detectChanges();
    expect(el.querySelector('.coding-ask')).toBeNull();
    expect(el.querySelector('#coding-secondary_diagnosis-new')).not.toBeNull();
  });

  it('fragt bei der Hauptdiagnose nicht nach, wenn eine Frage sie beauftragt, auch nicht beim Tausch', () => {
    const { el, http } = render(base({ scope: { MAIN_DIAGNOSIS: ['02'], SECONDARY_DIAGNOSIS: [], PROCEDURE: [] } }));
    const row = Array.from(el.querySelectorAll('tbody[data-target=SECONDARY_DIAGNOSIS] tr')).find((r) => r.textContent!.includes('N39.0'))!;
    Array.from(row.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent === 'Als Hauptdiagnose')!.click();
    expect(http.expectOne('/api/v1/processes/p-1/coding/changes').request.body.changes).toHaveLength(2);
  });

  it('zeigt ohne Angabe des Servers keinen Prüfumfang und fragt nie nach', () => {
    const { el } = render(base());
    expect(el.querySelector('.coding-scope')).toBeNull();
  });
});
