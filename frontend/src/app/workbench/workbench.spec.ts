import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Workbench } from './workbench';
import { detailJson, summary } from './fixtures';
import { Workspace } from './api';

describe('Workbench', () => {
  let http: HttpTestingController;
  let workspace: Workspace;

  beforeEach(() => {
    globalThis.localStorage?.clear();
    workspace = { folders: [], marks: [], queueColors: {} };
  });

  async function render(roles = ['gutachter'], queries: object = { own: [], shared: [] }, view: object = { settings: null }) {
    TestBed.configureTestingModule({ imports: [Workbench], providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Workbench);
    fixture.componentRef.setInput('user', { username: 'gutachterin.a', displayName: 'Gutachterin A', roles });
    fixture.detectChanges();
    http.expectOne('/api/v1/knowledge/dossier-profiles')
      .flush([{ id: 'public-reference.drg-akte', releaseId: 'drg-akte-2026.1', label: 'Krankenhausabrechnung (DRG)', validationLevel: 'PUBLIC_REFERENCE', reviewState: 'NEEDS_DOMAIN_REVIEW' }]);
    http.expectOne('/api/v1/queries').flush(queries);
    http.expectOne('/api/v1/preferences/view').flush(view);
    http.expectOne('/api/v1/system').flush({ product: 'NormaCase', platformVersion: '0.1.0', retentionMode: 'zero-retention' });
    http.expectOne('/api/v1/knowledge/releases').flush([{ releaseId: 'demo-g-2026.1', fields: [{ id: 'request_complete', type: 'truth', required: true }], evidenceRequirements: ['supporting_document'] }]);
    await fixture.whenStable();
    http.expectOne('/api/v1/workspace').flush(workspace);
    // Start ist „Alle Vorgänge“: alle vier Körbe werden geladen.
    for (const r of http.match((req) => req.url === '/api/v1/processes')) {
      const queue = r.request.params.get('queue');
      r.flush(queue === 'review'
        ? [summary('a'), summary('b', { displayName: 'Andere Person', outcome: 'NOT_SUPPORTED' })]
        : queue === 'technical'
          ? [summary('p', { externalReference: { system: 'plattform-demo', caseId: 'PF-2026-0001' }, state: 'TECHNICAL_CLARIFICATION', outcome: 'NOT_ASSESSED' })]
          : []);
    }
    await fixture.whenStable();
    fixture.detectChanges();
    http.expectOne('/api/v1/processes/a').flush(detailJson('a'));
    http.expectOne('/api/v1/knowledge/releases/demo-g-2026.1/presentation')
      .flush({ name: 'Pitch-Demo', fields: { request_complete: { label: 'Pflichtangaben vollständig' } }, evidenceRequirements: { supporting_document: { label: 'Synthetischer Nachweis' } } });
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  afterEach(() => {
    // Ansichtsänderungen gehen ins Konto; deren Antworten sind für die meisten Tests ohne Belang.
    http.match((r) => r.method === 'PUT' && r.url === '/api/v1/preferences/view').forEach((r) => r.flush({}));
    http.verify();
  });

  /** Beantwortet alle offenen Nachlade-Anfragen nach einer Aktion. */
  async function settle(fixture: { whenStable(): Promise<unknown>; detectChanges(): void }) {
    for (let round = 0; round < 5; round++) {
      await fixture.whenStable();
      fixture.detectChanges();
      const open = http.match(() => true);
      if (!open.length) return;
      for (const r of open) {
        // Eine Antwort kann eine andere Anfrage überholen (die Vorschau wechselt den Vorgang).
        if (r.cancelled) continue;
        const url = r.request.url;
        if (url === '/api/v1/processes') r.flush(r.request.params.get('queue') === 'review' ? [summary('a'), summary('b')] : []);
        else if (url.includes('/documents/')) r.flush(new Blob(['x'], { type: 'image/png' }));
        else if (url.startsWith('/api/v1/processes/')) r.flush(detailJson(url.split('/').pop()!));
        else if (url === '/api/v1/workspace') r.flush(workspace);
        else r.flush({});
      }
    }
  }

  it('zeigt Arbeitslisten und Ablage wie im bisherigen Fallexplorer, Vorgänge und die Fallakte', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    const nav = el.querySelector('.explorer')!.textContent!;
    for (const list of ['Zur Freigabe vorbereitet', 'Informationen nachfordern', 'Gegenprüfung erforderlich', 'Technische Klärung',
      'Unterlagensichtung', 'Meine Ablage', 'Bestätigt', 'Versendet']) {
      expect(nav).toContain(list);
    }
    expect(el.querySelector('.nav-item[aria-current=true]')!.textContent).toContain('Alle Vorgänge');
    expect(el.querySelector('.nav-item[aria-current=true] .nav-count')!.textContent).toBe('2');
    expect(el.querySelector('tbody td.col-request')!.textContent).toContain('Pitch-Demo');
    expect(el.querySelector('tbody td.col-next')!.textContent).toContain('Ergebnis „erfüllt“ prüfen');
    expect(el.querySelectorAll('.case-table tbody tr').length).toBe(2);
    expect(el.querySelector('.case-title')!.textContent).toContain('Synthetische Person a');
    expect(el.querySelector('.outcome-badge')!.textContent).toContain('Voraussetzungen erfüllt');
    expect(el.querySelector('.tree')!.textContent).toContain('Pflichtangaben vollständig');
    expect(el.textContent).not.toMatch(/\bSUPPORTED\b|IN_REVIEW|request_complete/);
  });

  it('zeigt in der Übersicht Fachbereiche und öffnet sie gefiltert', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    (el.querySelector('.nav-item.overview') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('#tool-title')!.textContent).toContain('Übersicht');
    const tiles = el.querySelectorAll('.area-tile');
    expect(tiles.length).toBe(1);
    expect(tiles[0].querySelector('.area-title')!.textContent).toContain('Pitch-Demo');
    expect(tiles[0].querySelector('.area-open strong')!.textContent).toBe('2');
    expect(tiles[0].querySelector('.area-queues')!.textContent).toContain('Zur Freigabe vorbereitet');
    (tiles[0].querySelector('.area-queues button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.tool-view')).toBeNull();
    expect(el.querySelector('.nav-item[aria-current=true]')!.textContent).toContain('Zur Freigabe vorbereitet');
    expect(el.querySelectorAll('.case-table tbody tr').length).toBe(2);
    await settle(fixture);
  });

  it('filtert per Suche', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const search = el.querySelector<HTMLInputElement>('input[type=search]')!;
    search.value = 'andere';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelectorAll('.case-table tbody tr').length).toBe(1);
    // Der bisher aktive Vorgang ist herausgefiltert: Die Vorschau zeigt den ersten sichtbaren statt eines unsichtbaren.
    http.expectOne('/api/v1/processes/b').flush(detailJson('b'));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.querySelector('.case-table tbody tr.active')!.getAttribute('data-id')).toBe('b');

    // Findet die Suche nichts, bleibt auch die Vorschau leer.
    search.value = 'gibt es nicht';
    search.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelector('.reading-pane')!.textContent).toContain('Wähle einen Vorgang');
  });

  it('bestätigt die Auswahl gesammelt und lädt neu', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLInputElement>('thead input[type=checkbox]')!.click();
    fixture.detectChanges();
    const button = Array.from(el.querySelectorAll<HTMLButtonElement>('.commandbar button')).find((b) => b.getAttribute('title') === 'Auswahl bestätigen')!;
    expect(button.disabled).toBe(false);
    button.click();

    const request = http.expectOne('/api/v1/processes/confirmation');
    expect(request.request.body).toEqual({ processIds: ['a', 'b'] });
    request.flush([{ processId: 'a', result: 'CONFIRMED' }, { processId: 'b', result: 'CONFIRMED' }]);
    await settle(fixture);
    expect(el.querySelector('.toast')!.textContent).toContain('2 von 2');
  });

  it('bestätigt aus der Fallakte', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    Array.from(el.querySelectorAll<HTMLButtonElement>('.next-step button')).find((b) => b.textContent!.includes('Bestätigen'))!.click();
    http.expectOne('/api/v1/processes/a/confirmation').flush(null, { status: 204, statusText: 'No Content' });
    await settle(fixture);
    expect(el.querySelector('.toast')!.textContent).toContain('bestätigt');
  });

  it('meldet das Vier-Augen-Prinzip verständlich', async () => {
    const fixture = await render(['gutachter', 'freigabe']);
    fixture.componentInstance['act']('a', { kind: 'approve' });
    http.expectOne('/api/v1/processes/a/approval')
      .flush({ type: 'https://normacase.local/problems/four-eyes', status: 409 }, { status: 409, statusText: 'Conflict' });
    await settle(fixture);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role=alert]')!.textContent).toContain('nicht selbst freigeben');
  });

  it('bedient die Liste per Tastatur', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLElement>('tbody tr')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    fixture.detectChanges();
    expect(el.querySelectorAll('tbody tr')[1].classList).toContain('active');
    await settle(fixture);
    el.querySelectorAll<HTMLElement>('tbody tr')[1].dispatchEvent(new KeyboardEvent('keydown', { key: ' ' }));
    fixture.detectChanges();
    expect(el.querySelectorAll('tbody tr')[1].getAttribute('data-selected')).toBe('true');
  });

  it('färbt Zeilen standardmäßig und lässt sich abschalten', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.case-table')!.classList).toContain('row-colors');
    expect(el.querySelector('tbody tr')!.getAttribute('data-tone')).toBe('ready');
    const toggle = Array.from(el.querySelectorAll<HTMLLabelElement>('.commandbar label')).find((l) => l.textContent!.includes('Zeilenfärbung'))!.querySelector('input')!;
    toggle.click();
    fixture.detectChanges();
    expect(el.querySelector('.case-table')!.classList).not.toContain('row-colors');
    // Die Ansicht geht ins Konto, nicht in den Browser.
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/preferences/view');
    expect(put.request.body.settings.rowColors).toBe(false);
    expect(put.request.body.settings.queries).toBeUndefined();
    put.flush({});
    expect(localStorage.getItem('normacase.workbench.view.v2.gutachterin.a')).toBeNull();
  });

  it('übernimmt die Ansicht aus dem Konto und die aus dem Browser nur, wenn das Konto noch keine hat', async () => {
    localStorage.setItem('normacase.workbench.view.v2.gutachterin.a', JSON.stringify({ rowColors: false, density: 'compact' }));
    const fixture = await render(['gutachter'], { own: [], shared: [] }, { settings: { columns: ['number', 'status'], rowColors: true, density: 'comfortable', sort: { key: 'status', asc: false } } });
    const el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    expect(el.querySelector('.case-table')!.getAttribute('data-density')).toBe('comfortable');
    expect(el.querySelector('.case-table')!.classList).toContain('row-colors');
    expect(localStorage.getItem('normacase.workbench.view.v2.gutachterin.a')).toBeNull();
    http.expectNone((r) => r.method === 'PUT' && r.url === '/api/v1/preferences/view');
  });

  it('übernimmt die Ansicht aus dem Browser einmal ins Konto', async () => {
    localStorage.setItem('normacase.workbench.view.v2.gutachterin.a', JSON.stringify({ rowColors: false, density: 'compact' }));
    await render();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/preferences/view');
    expect(put.request.body.settings).toMatchObject({ rowColors: false, density: 'compact' });
    put.flush({});
    expect(localStorage.getItem('normacase.workbench.view.v2.gutachterin.a')).toBeNull();
  });

  it('zeigt die Auftragsart als wählbare Spalte mit Bezeichnung aus dem Aktenprofil', async () => {
    const fixture = await render();
    const wb = fixture.componentInstance as unknown as { cellText(p: unknown, c: string): string; updateView(v: object): void };
    expect(wb.cellText(summary('x', { orderType: { id: 'FOLGEAUFTRAG', label: 'Folgeauftrag' } }), 'orderType')).toBe('Folgeauftrag');
    expect(wb.cellText(summary('y'), 'orderType')).toBe('');
    wb.updateView({ columns: ['number', 'orderType'] });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('.case-table thead tr:first-child th')).map((th) => th.textContent!.trim())).toContain('Auftragsart');
    // Auswahlliste statt Freitext, wie bei Prüfanlass und Bearbeitungsstand.
    expect(el.querySelector('select[aria-label="Filter für Auftragsart"]')).not.toBeNull();
  });

  it('passt Spalten über die Spaltenoptionen an', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const headers = () => Array.from(el.querySelectorAll('.case-table thead tr:first-child th')).map((th) => th.textContent!.trim()).filter(Boolean);
    expect(headers()).toEqual(['Fall / Auftrag', 'Vorgangsnummer', 'Bearbeitungsstand', 'Prüfanlass', 'Nächster Schritt', 'Prüfergebnis', 'Dokumente']);

    Array.from(el.querySelectorAll<HTMLButtonElement>('.commandbar button')).find((b) => b.textContent!.includes('Spaltenoptionen'))!.click();
    fixture.detectChanges();
    // Ziehen geht auch per Tastatur: Griff fokussieren, Pfeil hoch.
    el.querySelector<HTMLButtonElement>('[aria-label="Vorgangsnummer verschieben, Position 2 von 7"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
    fixture.detectChanges();
    expect(el.querySelector('.column-options [role=status]')!.textContent).toContain('Vorgangsnummer steht jetzt an Position 1 von 7');
    el.querySelector<HTMLButtonElement>('[aria-label="Dokumente entfernen"]')!.click();
    fixture.detectChanges();
    const add = el.querySelector<HTMLSelectElement>('.column-options select')!;
    add.value = 'release';
    add.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('.column-options button[type=submit]')!.click();
    fixture.detectChanges();

    expect(headers()).toEqual(['Vorgangsnummer', 'Fall / Auftrag', 'Bearbeitungsstand', 'Prüfanlass', 'Nächster Schritt', 'Prüfergebnis', 'Regelwerk']);
    expect(el.querySelector('tbody td.col-release')!.textContent).toContain('demo-g-2026.1');
  });

  it('filtert je Spalte und speichert die Ansicht als Abfrage ohne Namensfilter', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    // Die Filterzeile ist wie im bisherigen Fallexplorer von Anfang an sichtbar.
    const result = el.querySelector<HTMLSelectElement>('select[aria-label="Filter für Prüfergebnis"]')!;
    result.value = 'Voraussetzungen nicht erfüllt';
    result.dispatchEvent(new Event('change'));
    const name = el.querySelector<HTMLInputElement>('input[aria-label="Filter für Fall / Auftrag"]')!;
    name.value = 'andere';
    name.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.querySelectorAll('.case-table tbody tr').length).toBe(1);
    // Die Vorschau rückt auf den sichtbaren Vorgang nach.
    http.expectOne('/api/v1/processes/b').flush(detailJson('b'));

    fixture.componentInstance['saveQuery']('Nicht erfüllt');
    const saved = http.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/queries');
    expect(saved.request.body).toMatchObject({ name: 'Nicht erfüllt', sharedWith: null, definition: { queue: 'all', filters: { result: 'Voraussetzungen nicht erfüllt' } } });
    expect(JSON.stringify(saved.request.body)).not.toContain('andere');
    saved.flush({ id: 'q1', name: 'Nicht erfüllt', owner: 'gutachterin.a', sharedWith: null, editable: true, updatedAt: '2026-12-04T10:00:00Z', definition: saved.request.body.definition });
    http.expectOne('/api/v1/queries').flush({ own: [{ id: 'q1', name: 'Nicht erfüllt', owner: 'gutachterin.a', sharedWith: null, editable: true, updatedAt: '2026-12-04T10:00:00Z', definition: saved.request.body.definition }], shared: [] });
    fixture.detectChanges();
    expect(el.querySelector('.explorer')!.textContent).toContain('Nicht erfüllt');
  });

  it('filtert mit dem Abfrage-Editor nach Bedingungen und speichert sie ohne Namensfelder', async () => {
    localStorage.clear();
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const rows = () => el.querySelectorAll('.case-table tbody tr').length;
    expect(rows()).toBe(2);
    el.querySelector<HTMLButtonElement>('.query-editor-toggle')!.click();
    fixture.detectChanges();
    const editor = () => el.querySelector('nc-query-editor')!;
    const change = (sel: string, value: string) => {
      const e = editor().querySelector<HTMLSelectElement | HTMLInputElement>(sel)!;
      e.value = value;
      e.dispatchEvent(new Event(e instanceof HTMLSelectElement ? 'change' : 'input'));
      fixture.detectChanges();
    };
    Array.from(editor().querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent!.includes('Bedingung hinzufügen'))!.click();
    fixture.detectChanges();
    change('select[aria-label="Feld Zeile 1"]', 'result');
    change('select[aria-label="Operator Zeile 1"]', 'is');
    // Für „ist“ bietet der Editor die Werte der Liste zur Auswahl an.
    change('select[aria-label="Wert Zeile 1"]', 'Voraussetzungen nicht erfüllt');
    expect(rows()).toBe(1);
    http.expectOne('/api/v1/processes/b').flush(detailJson('b'));
    expect(el.querySelector('.query-editor-toggle .count')!.textContent).toBe('1');

    // Oder mit einer Namensbedingung: gilt in der Sitzung, wird aber nicht gespeichert.
    Array.from(editor().querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent!.includes('Bedingung hinzufügen'))!.click();
    fixture.detectChanges();
    change('select[aria-label="Verknüpfung Zeile 2"]', 'or');
    change('select[aria-label="Feld Zeile 2"]', 'subject');
    change('input[aria-label="Wert Zeile 2"]', 'VG-a');
    expect(editor().textContent).toContain('gelten nur in dieser Sitzung');
    fixture.componentInstance['saveQuery']('Nicht erfüllt');
    const saved = http.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/queries');
    const stored = { queries: [{ name: 'Nicht erfüllt', ...saved.request.body.definition }] };
    expect(stored.queries[0].clauses).toEqual([{ join: 'and', grouped: false, field: 'result', op: 'is', value: 'Voraussetzungen nicht erfüllt', value2: '' }]);
    expect(JSON.stringify(saved.request.body)).not.toContain('VG-a');
    saved.flush({});
    http.expectOne('/api/v1/queries').flush({ own: [], shared: [] });

    // Zurücksetzen leert auch den Editor; die Abfrage stellt die Bedingung wieder her.
    fixture.componentInstance['clearAllFilters']();
    fixture.detectChanges();
    expect(rows()).toBe(2);
    fixture.componentInstance['openQuery'](stored.queries[0]);
    await settle(fixture);
    expect(rows()).toBe(1);
    expect(editor()).not.toBeNull();
  });

  it('übernimmt Browser-Abfragen einmal ins Konto und zeigt geteilte Abfragen anderer', async () => {
    localStorage.setItem('normacase.workbench.view.v2.gutachterin.a', JSON.stringify({
      queries: [{ name: 'Alt', queue: 'all', columns: ['number'], filters: { subject: 'Kessler', status: 'Bestätigt' }, sort: { key: 'number', asc: true } }],
    }));
    const shared = { id: 's1', name: 'Fristen Team', owner: 'gutachter.b', sharedWith: 'gutachter', editable: false, updatedAt: '2026-12-04T10:00:00Z',
      definition: { queue: 'all', columns: ['number', 'expires'], filters: {}, clauses: [], sort: { key: 'expires', asc: true } } };
    const fixture = await render(['gutachter'], { own: [], shared: [shared] });
    const el = fixture.nativeElement as HTMLElement;
    const migrate = http.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/queries');
    expect(migrate.request.body).toMatchObject({ name: 'Alt', sharedWith: null, definition: { filters: { status: 'Bestätigt' } } });
    expect(JSON.stringify(migrate.request.body)).not.toContain('Kessler');
    migrate.flush({});
    http.expectOne('/api/v1/queries').flush({ own: [{ ...shared, id: 'o1', name: 'Alt', owner: 'gutachterin.a', editable: true, sharedWith: null }], shared: [shared] });
    fixture.detectChanges();
    // Nach der Übernahme bleibt im Browser nichts.
    expect(localStorage.getItem('normacase.workbench.view.v2.gutachterin.a')).toBeNull();
    const explorer = el.querySelector('.explorer')!.textContent!;
    expect(explorer).toContain('Geteilte Abfragen');
    expect(explorer).toContain('Fristen Team');
    expect(explorer).toContain('gutachter.b');

    // Teilen beim Speichern mit einer eigenen Rolle.
    fixture.componentInstance['openQueryDialog']();
    fixture.detectChanges();
    const select = el.querySelector<HTMLSelectElement>('#query-share')!;
    expect(Array.from(select.options).map((o) => o.textContent!.trim())).toEqual(['Niemandem', 'Allen mit der Rolle Gutachter']);
    select.value = 'gutachter';
    select.dispatchEvent(new Event('change'));
    el.querySelector<HTMLInputElement>('#query-name')!.value = 'Alt';
    el.querySelector<HTMLFormElement>('.dialog-form')!.dispatchEvent(new Event('submit'));
    // Gleichnamige eigene Abfrage wird ersetzt, nicht doppelt angelegt.
    const update = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/queries/o1');
    expect(update.request.body.sharedWith).toBe('gutachter');
    update.flush({});
    http.expectOne('/api/v1/queries').flush({ own: [], shared: [] });
  });

  it('blendet die Vorschau mit F4 aus, öffnet mit Doppelklick und kehrt zurück', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.list-and-pane')!.getAttribute('data-pane')).toBe('bottom');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'F4' }));
    fixture.detectChanges();
    expect(el.querySelector('.reading-pane')).toBeNull();
    expect(Array.from(el.querySelectorAll('.commandbar button')).some((b) => b.getAttribute('title') === 'Details einblenden (F4)' && b.getAttribute('aria-pressed') === 'false')).toBe(true);

    el.querySelector<HTMLElement>('tbody tr')!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
    await settle(fixture);
    expect(el.querySelector('.opened-case .reading-pane')).not.toBeNull();
    expect(el.querySelector('.case-table')).toBeNull();
    expect(el.querySelector('.tab-panel.split .split-right')).not.toBeNull();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', altKey: true }));
    await settle(fixture);
    expect(el.querySelector('.case-table')).not.toBeNull();
  });

  it('wählt mit Strg und Umschalt mehrere Vorgänge', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const rows = () => el.querySelectorAll<HTMLElement>('.case-table tbody tr');
    rows()[0].dispatchEvent(new MouseEvent('click', { bubbles: true }));
    rows()[1].dispatchEvent(new MouseEvent('click', { bubbles: true, shiftKey: true }));
    await settle(fixture);
    expect(Array.from(rows()).every((r) => r.getAttribute('data-selected') === 'true')).toBe(true);
    rows()[0].dispatchEvent(new MouseEvent('click', { bubbles: true, ctrlKey: true }));
    fixture.detectChanges();
    expect(rows()[0].getAttribute('data-selected')).toBe('false');
    await settle(fixture);
  });

  it('bedient die Menüleiste wie im bisherigen Fallexplorer', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const item = (label: string) => Array.from(el.querySelectorAll<HTMLButtonElement>('.menubar .menu-list button')).find((b) => b.textContent!.includes(label))!;
    expect(Array.from(el.querySelectorAll('.menubar summary')).map((s) => s.textContent!.trim())).toEqual(['Datei', 'Bearbeiten', 'Ansicht', 'Fälle', 'Extras', 'Hilfe']);

    item('Alle sichtbaren auswählen').click();
    fixture.detectChanges();
    expect(el.querySelectorAll('.case-table tbody tr[data-selected=true]').length).toBe(2);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(el.querySelectorAll('.case-table tbody tr[data-selected=true]').length).toBe(0);

    item('Zeilendichte').click();
    item('Explorer ein/aus').click();
    fixture.detectChanges();
    expect(el.querySelector('.case-table')!.getAttribute('data-density')).toBe('compact');
    expect(el.classList).toContain('nav-collapsed');
    item('Ansicht zurücksetzen').click();
    fixture.detectChanges();
    expect(el.classList).not.toContain('nav-collapsed');
    await settle(fixture);
  });

  it('blendet Plattformfälle nur auf Wunsch ein, Zähler eingeschlossen', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const technical = () => Array.from(el.querySelectorAll('.nav-item')).find((b) => b.textContent!.includes('Technische Klärung'))!;
    expect(technical().querySelector('.nav-count')!.textContent).toBe('0');
    expect(el.textContent).not.toContain('PF-2026-0001');
    el.querySelector<HTMLInputElement>('.nav-toggle input')!.click();
    fixture.detectChanges();
    expect(technical().querySelector('.nav-count')!.textContent).toBe('1');
    expect(el.querySelector('.case-table')!.textContent).toContain('PF-2026-0001');
    await settle(fixture);
  });

  it('führt Meine Ablage wie im bisherigen Fallexplorer: Ordner, Lesezeichen, Markierung, Notiz, Kontextmenü', async () => {
    workspace = {
      folders: [{ id: 'f1', parentId: null, label: 'Rückfragen', color: '#497ab7' }, { id: 'f2', parentId: 'f1', label: 'Diese Woche', color: '#24708f' }],
      marks: [{ processId: 'b', folderId: 'f2', color: '#a54866', bookmark: true, note: 'Befund folgt' }],
      queueColors: { review: '#287554' },
    };
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    const nav = () => Array.from(el.querySelectorAll<HTMLButtonElement>('.explorer .nav-item'));
    const navText = () => nav().map((b) => `${b.querySelector('.nav-label')?.textContent?.trim()} ${b.querySelector('.nav-count')?.textContent?.trim()}`);

    // „Alle Vorgänge“ zeigt, was nicht in einem eigenen Ordner liegt; die Arbeitsliste zeigt alles.
    expect(navText()).toContain('Alle Vorgänge 1');
    expect(navText()).toContain('Zur Freigabe vorbereitet 2');
    expect(navText()).toContain('Lesezeichen 1');
    expect(navText()).toContain('Diese Woche 1');
    expect(navText()).toContain('Ohne eigenen Ordner 1');
    expect(el.querySelector<HTMLElement>('.explorer .nav-folder:nth-of-type(2)')?.style.paddingLeft).toBe('14px');
    expect(el.querySelector<HTMLElement>('.nav-dot[data-queue="review"]')?.style.background).toContain('rgb(40, 117, 84)');

    nav().find((b) => b.textContent?.includes('Diese Woche'))!.click();
    fixture.detectChanges();
    const row = el.querySelector<HTMLElement>('.case-table tbody tr')!;
    expect(row.textContent).toContain('Andere Person');
    expect(row.textContent).toContain('Befund folgt');
    expect(row.querySelector('.bookmark')?.getAttribute('aria-label')).toBe('Mit Lesezeichen');
    expect(row.querySelector('.mark-chip')).not.toBeNull();
    await settle(fixture);

    // Rechtsklick: Kontextmenü mit Untermenüs; „Aus Ordner entfernen“ schickt MOVE ohne Ordner.
    row.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: 40, clientY: 40 }));
    fixture.detectChanges();
    const items = Array.from(el.querySelectorAll<HTMLButtonElement>('.context-menu [role=menuitem]')).map((b) => b.textContent?.trim());
    expect(items).toEqual(expect.arrayContaining(['Öffnen', 'Lesezeichen entfernen', 'Aus Ordner entfernen', 'Notiz …', 'Bestätigen', 'Blau', 'Rückfragen']));
    Array.from(el.querySelectorAll<HTMLButtonElement>('.context-menu [role=menuitem]')).find((b) => b.textContent?.trim() === 'Aus Ordner entfernen')!.click();
    const move = http.expectOne('/api/v1/workspace/marks');
    expect(move.request.body).toEqual({ processIds: ['b'], command: 'MOVE', folderId: null });
    move.flush({ ...workspace, marks: [{ processId: 'b', folderId: null, color: '#a54866', bookmark: true, note: 'Befund folgt' }] });
    fixture.detectChanges();
    expect(el.querySelector('.context-menu')).toBeNull();
    expect(el.querySelectorAll('.case-table tbody tr').length).toBe(0);

    // Neuer Ordner über die Befehlsleiste; danach wird die Ablage neu geladen.
    Array.from(el.querySelectorAll<HTMLButtonElement>('.commandbar button')).find((b) => b.getAttribute('aria-label') === 'Neuer Ordner')!.click();
    fixture.detectChanges();
    const name = el.querySelector<HTMLInputElement>('.ablage-dialog input[type=text]')!;
    name.value = 'Gutachten zurück';
    name.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('.ablage-dialog .preset:nth-child(3)')!.click();
    fixture.detectChanges();
    el.querySelector<HTMLFormElement>('.ablage-dialog form')!.dispatchEvent(new Event('submit'));
    const create = http.expectOne('/api/v1/workspace/folders');
    expect(create.request.body).toEqual({ label: 'Gutachten zurück', color: '#3f8f5a', parentId: null });
    create.flush({ id: 'f3', parentId: null, label: 'Gutachten zurück', color: '#3f8f5a' });
    http.expectOne('/api/v1/workspace').flush(workspace);
    fixture.detectChanges();
    expect(el.querySelector('.ablage-dialog')).toBeNull();
    await settle(fixture);
  });
});
