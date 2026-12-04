import { Clause, FieldValue, QueryField, addDays, berlinDay, matches, newClause, storableClauses } from './query';

const today = '2026-12-04';

/** Vorgang als einfache Feldtabelle. */
function row(values: Partial<Record<QueryField, FieldValue>>): (f: QueryField) => FieldValue {
  return (f) => values[f] ?? { text: '' };
}

const c = (over: Partial<Clause>): Clause => ({ ...newClause(over.field ?? 'status'), ...over });

const unvollstaendig = row({
  status: { text: 'Informationen nachfordern' },
  result: { text: 'Angaben unvollständig' },
  expires: { text: '06.12.2026', day: '2026-12-06' },
  missing: { text: '3', number: 3 },
  queue: { text: 'Informationen nachfordern' },
});
const bereit = row({
  status: { text: 'Zur Freigabe vorbereitet' },
  result: { text: 'Unterstützt' },
  expires: { text: '20.12.2026', day: '2026-12-20' },
  missing: { text: '0', number: 0 },
  queue: { text: 'Zur Freigabe vorbereitet' },
});

describe('Abfrage', () => {
  it('findet wie im Beispiel des Issues: Frist in den nächsten 7 Tagen und Ergebnis = Angaben unvollständig', () => {
    const q = [
      c({ field: 'expires', op: 'next', value: '7' }),
      c({ join: 'and', field: 'result', op: 'is', value: 'angaben unvollständig' }),
    ];
    expect(matches(q, unvollstaendig, today)).toBe(true);
    expect(matches(q, bereit, today)).toBe(false);
  });

  it('bindet Und stärker als Oder und wertet Klammern zuerst aus', () => {
    // A und B oder C  ==  (A und B) oder C
    const a = c({ field: 'missing', op: 'gt', value: '5' });            // falsch für beide
    const b = c({ join: 'and', field: 'status', op: 'contains', value: 'freigabe' });
    const cc = c({ join: 'or', field: 'result', op: 'contains', value: 'unvollständig' });
    expect(matches([a, b, cc], unvollstaendig, today)).toBe(true);
    expect(matches([a, b, cc], bereit, today)).toBe(false);
    // A und (B oder C): mit Klammer um B und C
    const grouped = [c({ field: 'missing', op: 'lt', value: '5' }), b, { ...cc, grouped: true }];
    expect(matches(grouped, unvollstaendig, today)).toBe(true);
    expect(matches(grouped, bereit, today)).toBe(true);
    const groupedFalse = [a, b, { ...cc, grouped: true }];
    expect(matches(groupedFalse, unvollstaendig, today)).toBe(false);
  });

  it('kennt Operatoren je Feldart und ignoriert halb ausgefüllte Zeilen', () => {
    expect(matches([c({ field: 'missing', op: 'between', value: '1', value2: '3' })], unvollstaendig, today)).toBe(true);
    expect(matches([c({ field: 'missing', op: 'eq', value: '0' })], bereit, today)).toBe(true);
    expect(matches([c({ field: 'expires', op: 'lt', value: '2026-12-10' })], unvollstaendig, today)).toBe(true);
    expect(matches([c({ field: 'expires', op: 'between', value: '2026-12-25', value2: '2026-12-15' })], bereit, today)).toBe(true);
    expect(matches([c({ field: 'status', op: 'isNot', value: 'Zur Freigabe vorbereitet' })], bereit, today)).toBe(false);
    // Ohne Wert zählt die Zeile nicht; eine Liste wird nicht durch eine leere Zeile geleert.
    expect(matches([c({ field: 'status', op: 'is', value: '' })], bereit, today)).toBe(true);
    expect(matches([c({ field: 'missing', op: 'between', value: '1', value2: '' })], bereit, today)).toBe(true);
    // Abgelaufene Fristen liegen nicht „in den nächsten N Tagen“.
    const overdue = row({ expires: { text: '01.12.2026', day: '2026-12-01' } });
    expect(matches([c({ field: 'expires', op: 'next', value: '7' })], overdue, today)).toBe(false);
  });

  it('speichert keine Bedingungen auf Namensfelder und nur bekannte Felder mit passenden Operatoren', () => {
    const stored = storableClauses([
      { join: 'and', grouped: false, field: 'subject', op: 'contains', value: 'Kessler', value2: '' },
      { join: 'or', grouped: true, field: 'missing', op: 'contains', value: '3', value2: '' },
      { field: 'erfunden', op: 'is', value: 'x' },
      { join: 'and', grouped: true, field: 'result', op: 'is', value: 'x'.repeat(300) },
    ]);
    expect(stored.map((s) => s.field)).toEqual(['missing', 'result']);
    expect(stored[0]).toEqual({ join: 'or', grouped: false, field: 'missing', op: 'eq', value: '3', value2: '' });
    expect(stored[1].grouped).toBe(true);
    expect(stored[1].value.length).toBe(100);
    expect(storableClauses('kaputt')).toEqual([]);
  });

  it('rechnet Tage ohne Zeitzonenfehler und nimmt den deutschen Kalendertag', () => {
    expect(addDays('2026-12-30', 3)).toBe('2027-01-02');
    expect(addDays('2027-03-27', 2)).toBe('2027-03-29');
    expect(berlinDay('2026-12-04T23:30:00Z')).toBe('2026-12-05');
    expect(berlinDay(null)).toBeNull();
  });
});
