import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

// runs against the full compose stack, the synthetic host system demo-host delivered the processes
test.describe.configure({ mode: 'serial' });

async function login(page: Page, user: string) {
  await page.goto('/');
  await page.getByRole('button', { name: 'Anmelden' }).click();
  await page.locator('#username').fill(user);
  await page.locator('#password').fill('demo');
  await page.locator('#kc-login').click();
  const workbench = page.getByRole('navigation', { name: 'Arbeitslisten und Ablage' });
  const problem = page.getByRole('alert');
  await expect(workbench.or(problem)).toBeVisible();
  if (await problem.isVisible()) throw new Error(`Anmeldung fehlgeschlagen: ${await problem.textContent()} (${page.url()})`);
}

async function logout(page: Page) {
  await page.getByRole('button', { name: 'Abmelden' }).click();
  await expect(page.getByRole('heading', { name: 'Anmeldung' })).toBeVisible();
}

let caseNumber = '';

test('Gutachterin prüft eine Fallakte mit Dokumenten und bestätigt', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Zur Freigabe vorbereitet/ }).click();
  const row = page.locator('.case-table tbody tr').filter({ hasText: 'Voraussetzungen erfüllt' }).first();
  await expect(row).toBeVisible();
  caseNumber = (await row.locator('.col-number').textContent())!.trim();
  await row.click();

  const file = page.getByRole('region', { name: 'Fallakte' });
  await expect(file.locator('.case-title')).toBeVisible();
  await expect(file.locator('.outcome-badge')).toContainText('Voraussetzungen erfüllt');
  await expect(file.locator('.tree').first()).toBeVisible();
  await expect(file).not.toContainText('SUPPORTED');

  await file.getByRole('tab', { name: /Dokumente/ }).click();
  const firstPage = file.locator('.sheet img').first();
  await expect(firstPage).toBeVisible();
  expect(await firstPage.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);

  const results = await new AxeBuilder({ page }).analyze();
  const serious = results.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical');
  expect(serious.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`)).toEqual([]);

  await file.getByRole('tab', { name: 'Prüfung' }).click();
  await file.getByRole('button', { name: /Bestätigen/ }).click();
  await expect(page.locator('.toast')).toContainText('Freigabe');
  await logout(page);
});

test('Fallakte: Fundstelle aus der Begründung, Formate, Großansicht und eigenes Fenster', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Gegenprüfung erforderlich/ }).click();
  await page.locator('.case-table tbody tr').filter({ hasText: 'KT-2026-208157' }).click();
  const file = page.getByRole('region', { name: 'Fallakte' });
  await expect(file.locator('.case-meta-line')).toContainText('KT-2026-208157');

  // mark aG, prescription and ID card are references, the ID card opens at its page
  await file.getByRole('button', { name: 'Alle aufklappen' }).click();
  await file.locator('.source-link').filter({ hasText: 'Schwerbehindertenausweis' }).first().click();
  await expect(file.getByRole('tab', { name: /Dokumente/ })).toHaveAttribute('aria-selected', 'true');
  await expect(file.locator('.file-item[aria-pressed=true]')).toContainText('Schwerbehindertenausweis');
  await expect(file.locator('.sheet.highlighted img')).toBeVisible();
  await expect(file.locator('.file-group h4')).toContainText(['Auftrag und Antrag', 'Ärztliche Unterlagen', 'Bescheide und Nachweise', 'Sonstige Unterlagen']);

  // fax as TIFF with pages rendered by the server, photo as JPEG, text export as text
  await file.locator('.file-item').filter({ hasText: 'Fax' }).click();
  const fax = file.locator('.sheet img').first();
  await expect(fax).toBeVisible();
  expect(await fax.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  await file.locator('.file-item').filter({ hasText: 'Foto' }).click();
  await expect(file.locator('.sheet img').first()).toBeVisible();
  await file.locator('.file-item').filter({ hasText: 'Textexport' }).click();
  await expect(file.locator('.reader-text')).toContainText('Terminübersicht');

  const results = await new AxeBuilder({ page }).analyze();
  const serious = results.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical');
  expect(serious.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`)).toEqual([]);

  await file.locator('.file-item').filter({ hasText: 'Verordnung' }).click();
  await file.getByRole('button', { name: 'Großansicht', exact: true }).click();
  await expect(page.locator('nc-pdf-reader.reader-max')).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.locator('nc-pdf-reader.reader-max')).toHaveCount(0);

  const [popup] = await Promise.all([page.waitForEvent('popup'), file.getByRole('button', { name: 'In neuem Fenster öffnen' }).click()]);
  await expect(popup.locator('.sheet img')).toBeVisible();
  expect(await popup.title()).toContain('Verordnung');
  // the window closes with the process
  await page.locator('.case-table tbody tr').filter({ hasNotText: 'KT-2026-208157' }).first().click();
  await expect.poll(() => popup.isClosed()).toBe(true);
  await logout(page);
});

test('Spaltenoptionen: Reihenfolge durch Ziehen', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Spaltenoptionen/ }).click();
  const names = page.locator('.column-list .column-name');
  await expect(names.first()).toHaveText('Fall / Auftrag');
  const source = await page.locator('.column-list li[data-column=number]').boundingBox();
  const target = await page.locator('.column-list li').first().boundingBox();
  await page.mouse.move(source!.x + source!.width / 2, source!.y + source!.height / 2);
  await page.mouse.down();
  await page.mouse.move(target!.x + target!.width / 2, target!.y + target!.height / 2, { steps: 8 });
  await page.mouse.up();
  await expect(names.first()).toHaveText('Vorgangsnummer');
  await page.getByRole('button', { name: 'Übernehmen' }).click();
  await expect(page.locator('.case-table thead tr:first-child th').nth(1)).toContainText('Vorgangsnummer');
  // reset so the following flows see the default view
  await page.getByRole('button', { name: /Spaltenoptionen/ }).click();
  await page.getByRole('button', { name: 'Standard wiederherstellen' }).click();
  await page.getByRole('button', { name: 'Übernehmen' }).click();
  await logout(page);
});

test('Freigabe durch eine zweite Person; das Fachsystem holt ab und NormaCase löscht', async ({ page, request }) => {
  expect(caseNumber).not.toBe('');
  await login(page, 'freigabe.c');
  await page.getByRole('button', { name: /^Bestätigt/ }).click();
  const row = page.locator('.case-table tbody tr').filter({ hasText: caseNumber });
  await row.click();
  const file = page.getByRole('region', { name: 'Fallakte' });
  await expect(file.locator('.case-meta-line')).toContainText(caseNumber);
  await file.getByRole('button', { name: /Freigeben/ }).click();
  await expect(page.locator('.toast')).toContainText('Abholung');

  const token = await request.post('http://localhost:8081/realms/normacase/protocol/openid-connect/token', {
    form: { grant_type: 'client_credentials', client_id: 'normacase-host', client_secret: 'synthetic-host-secret' },
  }).then((r) => r.json()).then((j) => j.access_token as string);
  const headers = { Authorization: `Bearer ${token}` };
  const messages = await request.get('/api/v1/outbound', { headers }).then((r) => r.json());
  const message = messages.find((m: { externalReference: { caseId: string } }) => m.externalReference.caseId === caseNumber);
  expect(message.result.approvedBy).toBe('freigabe.c');
  expect(message.result.confirmedBy).toBe('gutachterin.a');
  expect((await request.post(`/api/v1/outbound/${message.messageId}/acknowledgement`, { headers })).status()).toBe(204);

  await page.getByRole('button', { name: /^Versendet/ }).click();
  await page.locator('.case-table tbody tr').filter({ hasText: caseNumber }).click();
  await expect(file).toContainText('gelöscht');
  await logout(page);
});

test('Meine Ablage: Ordner, Kontextmenü, Lesezeichen und Notiz', async ({ page }, info) => {
  const folder = `Rückfragen KW ${48 + info.retry}`;
  await login(page, 'gutachter.b');
  const nav = page.getByRole('navigation', { name: 'Arbeitslisten und Ablage' });

  await page.getByRole('button', { name: 'Neuer Ordner' }).first().click();
  await page.getByRole('textbox', { name: 'Name', exact: true }).fill(folder);
  await page.getByRole('button', { name: 'Grün', exact: true }).click();
  await page.getByRole('button', { name: 'Speichern', exact: true }).click();
  await expect(nav.getByRole('button', { name: new RegExp(`^${folder}`) })).toBeVisible();

  await nav.getByRole('button', { name: /Informationen nachfordern/ }).click();
  await expect(nav.getByRole('button', { name: /Informationen nachfordern/ })).toHaveAttribute('aria-current', 'true');
  const row = page.locator('.case-table tbody tr').first();
  await expect(row.locator('.col-status')).toHaveText('Informationen nachfordern');
  const number = (await row.locator('.col-number').textContent())!.trim();
  await row.click({ button: 'right' });
  const menu = page.getByRole('menu', { name: 'Vorgangsaktionen' });
  await expect(menu).toBeVisible();
  const results = await new AxeBuilder({ page }).include('.context-menu').analyze();
  expect(results.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical').map((v) => v.id)).toEqual([]);
  await menu.getByRole('menuitem', { name: /Verschieben nach/ }).hover();
  await menu.getByRole('menuitem', { name: folder }).click();
  await expect(page.locator('.toast')).toContainText('Gespeichert');

  // the queue still shows the process, all processes no longer does, the folder does
  await expect(page.locator('.case-table tbody tr').filter({ hasText: number })).toHaveCount(1);
  await nav.getByRole('button', { name: new RegExp(`^${folder}`) }).click();
  const filed = page.locator('.case-table tbody tr').filter({ hasText: number });
  await expect(filed).toHaveCount(1);

  await filed.click();
  await filed.press('Shift+F10');
  await menu.getByRole('menuitem', { name: 'Lesezeichen setzen' }).click();
  await expect(filed.locator('.bookmark')).toBeVisible();
  await filed.click({ button: 'right' });
  await menu.getByRole('menuitem', { name: /Notiz/ }).click();
  await page.getByRole('textbox', { name: 'Notiz', exact: true }).fill('Rückruf Dienstag');
  await page.getByRole('button', { name: 'Speichern', exact: true }).click();
  await expect(filed.locator('.case-note')).toHaveText('Rückruf Dienstag');
  await expect(nav.getByRole('button', { name: /^Lesezeichen/ })).toContainText('1');

  await nav.getByRole('button', { name: /^Alle Vorgänge/ }).click();
  await expect(page.locator('.case-table tbody tr').filter({ hasText: number })).toHaveCount(0);
  await logout(page);
});

test('Abfragen: auf dem Server speichern und mit der Rolle Gutachter teilen', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Unterlagensichtung/ }).first().click();
  await page.getByRole('button', { name: 'Als Abfrage speichern', exact: true }).click();
  await page.locator('#query-name').fill('Unterlagen fürs Team');
  await page.locator('#query-share').selectOption('gutachter');
  await page.getByRole('button', { name: 'Speichern', exact: true }).click();
  const own = page.locator('.nav-query').filter({ hasText: 'Unterlagen fürs Team' });
  await expect(own).toContainText('geteilt');
  // after a new login with empty browser storage the query comes from the server
  await logout(page);
  await page.evaluate(() => localStorage.clear());
  await login(page, 'gutachterin.a');
  await expect(page.locator('.nav-query').filter({ hasText: 'Unterlagen fürs Team' })).toBeVisible();
  await logout(page);

  await login(page, 'gutachter.b');
  const shared = page.locator('.nav-query-shared').filter({ hasText: 'Unterlagen fürs Team' });
  await expect(shared).toContainText('gutachterin.a');
  await shared.click();
  await expect(page.locator('.case-table')).toHaveAttribute('aria-label', 'Unterlagensichtung');
  await logout(page);

  await login(page, 'gutachterin.a');
  // the delete button shows on hover
  const mine = page.locator('.nav-query').filter({ hasText: 'Unterlagen fürs Team' });
  await mine.hover();
  await mine.getByRole('button', { name: /löschen/ }).click();
  await expect(page.locator('.nav-query').filter({ hasText: 'Unterlagen fürs Team' })).toHaveCount(0);
  await logout(page);
});

test('Extras: Prüfwerkstatt mit Beispiel und Referenzfälle mit Abgleich', async ({ page }) => {
  await login(page, 'gutachterin.a');
  const extras = async (name: string) => {
    await page.locator('.menubar summary', { hasText: 'Extras' }).click();
    await page.getByRole('menuitem', { name }).click();
    await expect(page.getByRole('heading', { level: 2, name, exact: true })).toBeVisible();
  };

  await extras('Prüfwerkstatt');
  await page.getByLabel('Regelwerk', { exact: true }).selectOption({ label: 'Pitch-Demo – Synthetische Fallprüfung' });
  await page.getByLabel('Beispiel', { exact: true }).selectOption({ label: '3 · Vollständig – Voraussetzungen erfüllt' });
  await page.getByRole('button', { name: 'Beispiel laden' }).click();
  await page.getByRole('button', { name: 'Prüfen', exact: true }).click();
  await expect(page.locator('.verdict')).toContainText('Voraussetzungen erfüllt');
  await expect(page.getByRole('button', { name: /Snapshot exportieren/ })).toBeVisible();
  const results = await new AxeBuilder({ page }).analyze();
  expect(results.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical').map((v) => v.id)).toEqual([]);

  await extras('Referenzfälle');
  await page.getByRole('button', { name: 'Alle prüfen' }).click();
  await expect(page.getByText(/^13 von 13 Beispielen wie erwartet\.$/)).toBeVisible({ timeout: 30_000 });

  await extras('Massenfälle');
  await expect(page.getByText(/\d+ Plattformfälle/)).toBeVisible();
  await page.getByRole('button', { name: 'Zurück zu den Arbeitslisten' }).click();
  await expect(page.locator('.case-table')).toBeVisible();
  await logout(page);
});

test('Übersicht: Fachbereiche mit offenen Vorgängen, Klick öffnet den Bereich gefiltert', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.locator('.nav-item.overview').click();
  await expect(page.locator('#tool-title')).toHaveText('Übersicht');
  const drg = page.locator('.area-tile').filter({ hasText: 'Krankenhausabrechnungsprüfung (DRG)' });
  await expect(drg.locator('.area-open strong')).toHaveText('3');
  await expect(drg.locator('.badge')).toHaveText('Öffentliche Referenz');
  await drg.locator('.area-head').click();
  const rows = page.locator('.case-table tbody tr');
  await expect(rows).toHaveCount(3);
  for (const row of await rows.all()) await expect(row).toContainText('DRG-2026-');
  await logout(page);
});

test('Aktensichtung: große Akte nach der Frage geordnet', async ({ page }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Unterlagensichtung/ }).click();
  await page.locator('.case-table tbody tr').filter({ hasText: 'DRG-2026-300417' }).click();
  const file = page.getByRole('region', { name: 'Fallakte' });
  await expect(file.getByRole('tab', { name: /Aktensichtung/ })).toHaveAttribute('aria-selected', 'true');
  await expect(file.locator('.dossier-profile')).toContainText('fachlich nicht freigegeben');
  await expect(file.locator('.dossier-question')).toHaveCount(2);
  await expect(file.locator('.dossier-toolbar .count')).toHaveText('3000');
  const first = file.locator('.dossier-group').first();
  await expect(first).toHaveAttribute('data-level', 'QUESTION');
  await expect(first.locator('.dossier-item').first()).toContainText('Frage');
  await expect(file.locator('.dossier-group[data-level=DUPLICATE] .dossier-group-head')).toContainText('250');
  // preliminary and final discharge letter are nearly the same but both stay with the question
  await expect(file.locator('.dossier-similar')).toContainText('fast gleich');

  // filter by title and class, then open the document in the reader
  await file.locator('.dossier-filter').fill('Entlassungsbericht');
  await expect(first.locator('.dossier-item').filter({ hasText: 'fast gleich wie „Entlassungsbericht (vorläufig)“' })).toHaveCount(1);
  await file.locator('.dossier-item').first().click();
  await expect(file.getByRole('tab', { name: /Dokumente/ })).toHaveAttribute('aria-selected', 'true');
  await expect(file.locator('.file-item[aria-pressed=true]')).toContainText('Entlassungsbericht');

  // full text search, a word from the discharge letter finds exactly this document among 3000
  await file.getByRole('tab', { name: /Aktensichtung/ }).click();
  await file.locator('.dossier-search-input').fill('Kurzzeitpflege');
  await file.locator('.dossier-search').getByRole('button', { name: 'Suchen' }).click();
  const hits = file.locator('.dossier-hit');
  await expect(hits).toHaveCount(1);
  await expect(hits.first()).toContainText('Entlassungsbericht');
  await expect(hits.first().locator('mark')).toHaveText('Kurzzeitpflege');
  await expect(file.locator('.dossier-hits')).toContainText('von 3000 durchsuchbar');
  await hits.first().click();
  await expect(file.locator('.file-item[aria-pressed=true]')).toContainText('Entlassungsbericht');

  // first order, discharge letter delivered after the deadline, emergency report missing
  await page.locator('.case-table tbody tr').filter({ hasText: 'DRG-2026-300101' }).click();
  await expect(file.locator('.dossier-requests')).toContainText('Nach Frist eingegangen');
  await expect(file.locator('.dossier-requests')).toContainText('Fehlt');
  await logout(page);
});

test('Stellungnahme: offene Angaben laufend sehen, Beleg aus dem Leser, abschließen und freigeben', async ({ page, request }) => {
  await login(page, 'gutachterin.a');
  await page.getByRole('button', { name: /Unterlagensichtung/ }).click();
  await page.locator('.case-table tbody tr').filter({ hasText: 'DRG-2026-300214' }).click();
  const file = page.getByRole('region', { name: 'Fallakte' });
  // follow up order, documents from the previous order can be hidden without reordering the dossier
  await file.getByRole('tab', { name: /Aktensichtung/ }).click();
  await expect(file.locator('.dossier-order-type')).toContainText('Folgeauftrag · Vorauftrag DRG-2026-300214-1');
  await expect(file.locator('.dossier-group[data-level=QUESTION]')).toContainText('OP-Bericht');
  await file.locator('.dossier-only-new input').check();
  await expect(file.locator('.dossier-group[data-level=QUESTION]')).not.toContainText('OP-Bericht');
  await file.getByRole('tab', { name: /Stellungnahme/ }).click();
  const status = file.locator('.statement-status');
  await expect(status).toContainText('4 Angaben offen');
  const complete = file.locator('.next-step').getByRole('button', { name: /Stellungnahme abschließen/ });
  await expect(complete).toBeDisabled();

  // coding comparison, remove T84.5 and the synthetic grouper shows the impact
  const coding = file.locator('.coding');
  await expect(coding.locator('.coding-synthetic')).toContainText('erfundene Werte');
  await expect(coding.locator('.coding-side[data-side=hospital]')).toContainText('SYN-I11');
  await expect(coding.locator('.coding-delta')).toContainText('Keine Auswirkung');
  await coding.locator('tbody[data-target=SECONDARY_DIAGNOSIS] tr').filter({ hasText: 'T84.5' }).getByRole('button', { name: 'T84.5 streichen' }).click();
  await expect(coding.locator('.coding-side[data-side=assessor]')).toContainText('SYN-I12');
  await expect(coding.locator('.coding-delta')).toContainText('−1.880,00 €');
  await expect(coding.locator('tr[data-kind=REMOVE]')).toContainText('gestrichen');
  // scope up front, question 01 asks for main and secondary diagnoses but not procedures
  await expect(coding.locator('tbody[data-target=SECONDARY_DIAGNOSIS] .coding-scope')).toHaveText('Frage 01');
  await expect(coding.locator('tbody[data-target=PROCEDURE] .coding-scope')).toHaveText('nicht beauftragt');
  // replacing is not adding, unknown combination and no estimate, normacase asks first
  await coding.locator('tbody[data-target=PROCEDURE]').getByRole('button', { name: /Hinzufügen/ }).click();
  await expect(coding.locator('.coding-ask')).toContainText('Zu Prozeduren liegt keine Frage vor');
  await coding.getByRole('button', { name: 'Trotzdem ändern' }).click();
  await coding.locator('#coding-procedure-new').fill('8-930');
  await coding.getByRole('button', { name: 'Übernehmen' }).click();
  await expect(coding.locator('.coding-side[data-side=assessor]')).toContainText('Nicht gruppierbar');
  await expect(status).toContainText('Kodierung des MD ist nicht gruppierbar');
  await expect(status).toContainText('Geändert, obwohl keine Frage danach fragt: Prozeduren');
  await coding.locator('tbody[data-target=PROCEDURE] tr[data-kind=ADD]').getByRole('button', { name: 'Rückgängig: Änderung an 8-930' }).click();
  await expect(coding.locator('.coding-side[data-side=assessor]')).toContainText('SYN-I12');
  await expect(status).not.toContainText('nicht gruppierbar');
  await expect(status).not.toContainText('keine Frage danach');

  const q1 = file.locator('.statement-question[data-question="01"]');
  await q1.getByLabel('Angaben des Krankenhauses nicht bestätigt').check();
  await q1.locator('textarea').fill('T84.5 ist im Entlassungsbericht nicht belegt; nur Harnwegsinfekt (N39.0).');
  await q1.locator('textarea').blur();
  await expect(status).toContainText('Frage 01 Beleg aus der Akte fehlt');
  // a click on the open issue jumps to the field
  await status.getByRole('button', { name: /Frage 01 Beleg aus der Akte fehlt/ }).click();
  await expect(q1.getByRole('button', { name: /Blatt als Beleg übernehmen/ })).toBeFocused();
  await file.locator('.split-reader .file-item').filter({ hasText: 'Entlassungsbericht' }).click();
  await expect(q1).toContainText('Entlassungsbericht, Blatt 1');
  await q1.getByRole('button', { name: /Blatt als Beleg übernehmen/ }).click();
  await expect(q1.locator('.statement-evidence-list')).toContainText('Entlassungsbericht · Blatt 1');
  await expect(status).toContainText('Für diese Frage fehlen Unterlagen');

  const q2 = file.locator('.statement-question[data-question="02"]');
  await q2.getByLabel('Nicht beurteilbar, Unterlagen fehlen').check();
  await q2.locator('textarea').fill('Pflegebericht liegt nicht vor; Verweildauer nicht beurteilbar.');
  await q2.locator('textarea').blur();
  await expect(status).toContainText('Vollständig');
  await expect(q2.locator('.statement-save')).toContainText('Gespeichert');
  await expect(new AxeBuilder({ page }).include('.statement').include('.coding').analyze().then((r) => r.violations)).resolves.toEqual([]);

  await complete.click();
  await expect(page.locator('.toast')).toContainText('Stellungnahme abgeschlossen');
  await logout(page);

  await login(page, 'freigabe.c');
  await page.getByRole('button', { name: /^Bestätigt/ }).click();
  await page.locator('.case-table tbody tr').filter({ hasText: 'DRG-2026-300214' }).click();
  await file.getByRole('tab', { name: /Stellungnahme/ }).click();
  await expect(file.locator('.statement-status')).toContainText('kann nicht geändert werden');
  await expect(file.locator('.coding .coding-table button')).toHaveCount(0);
  await file.getByRole('button', { name: /Freigeben/ }).click();
  await expect(page.locator('.toast')).toContainText('Abholung');

  const token = await request.post('http://localhost:8081/realms/normacase/protocol/openid-connect/token', {
    form: { grant_type: 'client_credentials', client_id: 'normacase-host', client_secret: 'synthetic-host-secret' },
  }).then((r) => r.json()).then((j) => j.access_token as string);
  const messages = await request.get('/api/v1/outbound', { headers: { Authorization: `Bearer ${token}` } }).then((r) => r.json());
  const message = messages.find((m: { externalReference: { caseId: string } }) => m.externalReference.caseId === 'DRG-2026-300214');
  expect(message.result.confirmedBy).toBe('gutachterin.a');
  expect(message.result.statement.answers.map((a: { finding: string }) => a.finding)).toEqual(['NICHT_BESTAETIGT', 'NICHT_BEURTEILBAR']);
  expect(message.result.statement.coding.changes).toEqual([{ kind: 'REMOVE', target: 'SECONDARY_DIAGNOSIS', fromCode: 'T84.5', toCode: null }]);
  expect(message.result.statement.coding.assessorDrg).toBe('SYN-I12');
  expect(message.result.statement.answers[0].evidence).toEqual([{ documentId: 'entlassung', page: 1 }]);
  await logout(page);
});
