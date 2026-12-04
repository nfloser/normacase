"""Fiktive Aufträge zur Krankenhausabrechnungsprüfung (DRG) für die Aktensichtung.

Drei Vorgänge mit Auftrag (Auftragsart, Prüfgegenstand, Bezugszeitraum, angeforderte Unterlagen) und Dokumentklassen
nach der KDL; einer ist ein Folgeauftrag mit den Unterlagen des Vorauftrags. Die Dokumente sind Textexporte, wie sie aus Krankenhausinformationssystemen kommen. Der dritte Vorgang ist eine
große Akte mit 3.000 Dokumenten, die in Teilen nachgeliefert wird.

Alles wird beim Einliefern erzeugt, deterministisch (fester Zufallsstartwert), damit wiederholtes Einliefern
denselben Inhalt sendet und die Idempotenz greift. Alle Personen, Einrichtungen und Werte sind frei erfunden.
Nur Standardbibliothek.
"""
import base64
import random
from datetime import date, timedelta

PROFILE = "public-reference.drg-akte"
SYSTEM = "fachsystem-demo"
HOSPITAL = "Klinikum Am Weserbogen (fiktiv)"
FOOTER = "Fiktives Dokument · alle Personen und Angaben frei erfunden · NormaCase-Demonstration"
# Fristen weit genug in der Zukunft, damit eingelieferte Unterlagen als fristgerecht gelten; eine Anforderung mit
# abgelaufener Frist zeigt, wie eine verspätete Nachlieferung aussieht.
REQUESTED_ON = "2026-11-20"
DUE_ON = "2027-01-15"


def de(iso: str) -> str:
    y, m, d = iso.split("-")
    return f"{d}.{m}.{y}"


def text(doc_id: str, title: str, issued: str | None, lines: list[str]) -> str:
    head = [HOSPITAL, title, f"Datum: {de(issued)}" if issued else "Datum: nicht lesbar", f"Dokumentnummer: {doc_id}", ""]
    return "\n".join(head + lines + ["", FOOTER]) + "\n"


def doc(doc_id: str, title: str, document_class: str | None, issued: str | None, lines: list[str],
        category: str = "MEDICAL", content: str | None = None) -> dict:
    body = content if content is not None else text(doc_id, title, issued, lines)
    out = {"id": doc_id, "title": title, "mediaType": "text/plain",
           "contentBase64": base64.b64encode(body.encode("utf-8")).decode(), "category": category}
    if issued:
        out["issuedOn"] = issued
    if document_class:
        out["documentClass"] = document_class
    return out


def request(document_class: str, requested_on: str = REQUESTED_ON, due_on: str = DUE_ON) -> dict:
    return {"documentClass": document_class, "requestedOn": requested_on, "dueOn": due_on}


# ------------------------------------------------------------------ Erstauftrag, primäre Fehlbelegung

def primary() -> dict:
    stay = ("2026-04-04", "2026-04-06")
    person = "Henrik Brandt, geb. 06.09.1992"
    docs = [
        doc("einweisung", "Verordnung von Krankenhausbehandlung", "AU050101", "2026-04-04", [
            f"Patient: {person}", "Diagnose: Synkope unklarer Genese, Sturz mit Kopfplatzwunde",
            "Einweisung durch: Praxis Dr. Ohlsen, Allgemeinmedizin (fiktiv)"], "ORDER"),
        doc("einsatz", "Einsatzprotokoll Rettungsdienst", "AU190101", "2026-04-04", [
            "Alarmierung 21:42 Uhr, Eintreffen 21:51 Uhr", "GCS 15, RR 98/60 mmHg, HF 112/min, SpO2 97 %",
            "Kurzzeitige Bewusstlosigkeit laut Ehefrau, ca. 1 Minute"]),
        doc("aufnahmebogen", "Aufnahmebogen", "AU010103", "2026-04-04", [
            "Aufnahme 22:30 Uhr über die Zentrale Notaufnahme", "Aufnahmegrund: Krankenhausbehandlung, vollstationär"]),
        doc("anamnese", "Anamnesebogen", "AU010101", "2026-04-04", [
            "Vorerkrankungen: keine bekannt", "Medikation: keine", "Familienanamnese: Vater plötzlicher Herztod mit 48 Jahren"]),
        doc("kurve-0404", "Pflegekurve 04.04.2026", "VL160106", "2026-04-04", ["Monitorüberwachung, Vitalzeichen stündlich"], "CARE"),
        doc("kurve-0405", "Pflegekurve 05.04.2026", "VL160106", "2026-04-05", ["Monitor ohne Rhythmusstörungen"], "CARE"),
        doc("labor-0404", "Laborbefund intern 04.04.2026", "LB120103", "2026-04-04", [
            "Troponin T hs 9 ng/l (Referenz < 14)", "Natrium 138 mmol/l, Kalium 4,1 mmol/l", "Hb 14,2 g/dl"]),
        doc("roentgen-thorax", "Röntgen Thorax", "DG020110", "2026-04-05", ["Kein Infiltrat, Herz normal groß"]),
        doc("vorbefund-2025", "Befunde extern: Langzeit-EKG", "AD020208", "2025-03-12", [
            "Langzeit-EKG über 24 Stunden ohne höhergradige Rhythmusstörungen (Vorbefund)"]),
        doc("pflegebericht", "Pflegebericht", "VL160105", "2026-04-06", ["Mobil, selbstständig, Entlassung nach Hause"], "CARE"),
        doc("foto-ohne-datum", "Foto eines handschriftlichen Zettels", None, None, ["unleserlich"], "OTHER"),
    ]
    later = [
        doc("entlassung", "Entlassungsbericht", "AD010103", "2026-04-06", [
            "Hauptdiagnose: R55 Synkope und Kollaps", "Verlauf: Monitorüberwachung 36 Stunden ohne Befund",
            "Empfehlung: Kardiologische Abklärung ambulant"]),
    ]
    # Doppelt geliefert: derselbe Entlassungsbericht noch einmal unter anderer Kennung.
    later.append({**later[0], "id": "entlassung-fax", "title": "Entlassungsbericht (Fax)"})
    return {
        "number": "DRG-2026-300101", "displayName": "Brandt, Henrik · DRG · Primäre Fehlbelegung",
        "order": {"profile": PROFILE, "orderType": "ERSTAUFTRAG", "period": {"from": stay[0], "to": stay[1]},
                  "questions": [{"id": "01", "topic": "PRIMAERE_FEHLBELEGUNG",
                                 "text": "Bestand die medizinische Notwendigkeit der Aufnahme in ein Krankenhaus zur stationären Behandlung?"}],
                  "requestedDocuments": [request("AD010103", "2026-10-15", "2026-10-19"), request("AU190102"),
                                         request("AU010103"), request("AU010101"), request("VL160106"), request("LB120103")]},
        "documents": docs, "later": [later],
    }


# ------------------------------------------------------------------ Folgeauftrag, Kodierprüfung und Verweildauer

def coding() -> dict:
    stay = ("2026-09-01", "2026-09-12")
    person = "Ilse Vogt, geb. 14.02.1951"
    start = date.fromisoformat(stay[0])
    days = [(start + timedelta(days=i)).isoformat() for i in range(12)]
    docs = [
        doc("einweisung", "Verordnung von Krankenhausbehandlung", "AU050101", stay[0], [
            f"Patientin: {person}", "Diagnose: Coxarthrose rechts, elektive Hüft-TEP"], "ORDER"),
        doc("aufnahmebogen", "Aufnahmebogen", "AU010103", stay[0], ["Elektive Aufnahme 07:30 Uhr"]),
        doc("op-bericht", "OP-Bericht Hüft-TEP rechts", "OP150103", "2026-09-02", [
            "Implantation einer zementfreien Hüfttotalendoprothese rechts", "Blutverlust ca. 450 ml"]),
        doc("roentgen-postop", "Röntgen Hüfte rechts postoperativ", "DG020110", "2026-09-03", ["Regelrechte Prothesenlage"]),
        doc("sono-abdomen", "Sonographie Abdomen", "DG020111", "2026-09-06", ["Kein freie Flüssigkeit, Harnstau rechts Grad I"]),
        doc("verlegung", "Verlegungsbericht intern", "AD010106", "2026-09-06", [
            "Verlegung von Orthopädie auf Innere Medizin wegen Harnwegsinfekt mit Fieber"]),
        doc("entlassung", "Entlassungsbericht", "AD010103", stay[1], [
            "Hauptdiagnose: M16.1 Sonstige primäre Koxarthrose", "Nebendiagnose: N39.0 Harnwegsinfektion",
            "Verlauf: postoperativ Fieber ab Tag 4, antibiotische Therapie, Entlassung in Anschlussheilbehandlung"]),
        doc("konsil-ohne-klasse", "Konsil Urologie", None, "2026-09-07", ["Konservatives Vorgehen empfohlen"]),
        doc("scan-ohne-angaben", "Scan ohne Kopfzeile", None, None, ["Seite 2 von 3"], "OTHER"),
    ]
    for i, day in enumerate(days):
        docs.append(doc(f"kurve-{day}", f"Pflegekurve {de(day)}", "VL160106", day,
                        [f"Temperatur {37.1 + (0.9 if 3 <= i <= 6 else 0):.1f} °C".replace(".", ",")], "CARE"))
        if i % 3 == 0:
            docs.append(doc(f"labor-{day}", f"Laborbefund intern {de(day)}", "LB120103", day,
                            [f"CRP {12 + (90 if 3 <= i <= 6 else 0)} mg/l", "Leukozyten im Normbereich" if i < 3 else "Leukozytose"]))
    # Folgeauftrag: Einweisung, Aufnahme, OP, Röntgen, Entlassungsbericht und Pflegekurven lagen schon im
    # Vorauftrag vor und kommen erneut mit; neu sind Verlegung, Sonographie, Konsil, Labor und der Scan.
    previous = ["einweisung", "aufnahmebogen", "op-bericht", "roentgen-postop", "entlassung"] + [f"kurve-{d}" for d in days]
    return {
        "number": "DRG-2026-300214", "displayName": "Vogt, Ilse · DRG · Folgeauftrag Kodierung und Verweildauer",
        "order": {"profile": PROFILE, "orderType": "FOLGEAUFTRAG",
                  "previousOrder": {"reference": "DRG-2026-300214-1", "completedOn": "2026-10-28", "documentIds": previous},
                  "period": {"from": stay[0], "to": stay[1]},
                  "questions": [
                      {"id": "01", "topic": "KODIERPRUEFUNG", "text": "Sind Haupt- und Nebendiagnosen korrekt kodiert?",
                       "codingScope": ["MAIN_DIAGNOSIS", "SECONDARY_DIAGNOSIS"]},
                      {"id": "02", "topic": "SEKUNDAERE_FEHLBELEGUNG",
                       "text": "War die stationäre Behandlung in vollem Umfang medizinisch notwendig?"}],
                  "requestedDocuments": [request(c) for c in ("AD010103", "OP150103", "VL160106", "VL160105", "AD010106", "LB120103")],
                  # Abgerechnet mit T84.5; der Entlassungsbericht nennt nur den Harnwegsinfekt. DRG-Kennungen synthetisch.
                  "hospitalCoding": {"billedDrg": "SYN-I11", "mainDiagnosis": "M16.1",
                                     "secondaryDiagnoses": ["N39.0", "T84.5"], "procedures": ["5-820.00"]}},
        "documents": docs, "later": [],
    }


# ------------------------------------------------------------------ große Akte

LARGE_TOTAL = 3000
BATCH = 100


def large() -> dict:
    rnd = random.Random(300417)
    stay = ("2026-06-02", "2026-08-14")
    start = date.fromisoformat(stay[0])
    days = [(start + timedelta(days=i)).isoformat() for i in range((date.fromisoformat(stay[1]) - start).days + 1)]
    docs: list[dict] = []

    def add(d):
        docs.append(d)

    add(doc("einweisung", "Verordnung von Krankenhausbehandlung", "AU050101", stay[0], [
        "Patientin: Ruth Kessler, geb. 22.11.1946", "Diagnose: Pneumonie, Exsikkose"], "ORDER"))
    add(doc("notaufnahme", "Notaufnahmebericht", "AU190102", stay[0], ["Aufnahme über ZNA, SpO2 86 % unter Raumluft"]))
    add(doc("aufnahmebogen", "Aufnahmebogen", "AU010103", stay[0], ["Notfallaufnahme"]))
    add(doc("anamnese", "Anamnesebogen", "AU010101", stay[0], ["Vorerkrankungen: Herzinsuffizienz NYHA III, Diabetes Typ 2"]))
    for n, day in enumerate(("2026-06-09", "2026-06-30", "2026-07-21", "2026-08-04")):
        add(doc(f"verlegung-{n + 1}", f"Verlegungsbericht intern {de(day)}", "AD010106", day,
                ["Verlegung zwischen Intensivstation und Normalstation"]))
    for n, day in enumerate(("2026-06-10", "2026-07-02", "2026-07-25")):
        add(doc(f"op-{n + 1}", f"OP-Bericht {de(day)}", "OP150103", day, ["Eingriff laut Bericht"]))
    verlauf = [
        "Aufnahme über die Zentrale Notaufnahme mit Fieber, Husten und zunehmender Luftnot seit drei Tagen.",
        "Im Röntgen Thorax Infiltrat rechts basal, laborchemisch deutlich erhöhte Entzündungswerte.",
        "Kalkulierte antibiotische Therapie, zeitweise Überwachung auf der Intensivstation wegen Sauerstoffbedarf.",
        "Im Verlauf kardiale Dekompensation bei bekannter Herzinsuffizienz, Rekompensation unter Diuretika.",
        "Langsame Mobilisation mit Physiotherapie, Ernährung über Trinknahrung ergänzt.",
    ]
    # Fast gleiche Fassungen: vorläufiger und endgültiger Entlassungsbericht (nur Verweildauer und Entlassziel anders).
    add(doc("entlassung-vorlaeufig", "Entlassungsbericht (vorläufig)", "AD010103", "2026-08-13", [
        "Hauptdiagnose: J18.9 Pneumonie, nicht näher bezeichnet", *verlauf, "Verweildauer voraussichtlich 73 Tage"]))
    add(doc("entlassung", "Entlassungsbericht", "AD010103", stay[1], [
        "Hauptdiagnose: J18.9 Pneumonie, nicht näher bezeichnet", *verlauf, "Verweildauer 74 Tage", "Entlassung in Kurzzeitpflege"]))
    for day in days:
        for shift, shift_label in (("frueh", "Frühdienst"), ("spaet", "Spätdienst"), ("nacht", "Nachtdienst")):
            add(doc(f"kurve-{day}-{shift}", f"Pflegekurve {de(day)} {shift_label}",
                    "VL160106", day, [f"Temperatur {rnd.uniform(36.4, 38.9):.1f} °C".replace(".", ","),
                                      f"RR {rnd.randint(95, 160)}/{rnd.randint(55, 95)} mmHg"], "CARE"))
            add(doc(f"bericht-{day}-{shift}", f"Pflegebericht {de(day)} {shift_label}",
                    "VL160105", day, [rnd.choice(["Mobilisation an die Bettkante", "Lagerungswechsel zweistündlich",
                                                   "Nahrungsaufnahme gering", "Schläft durch", "Unruhig, desorientiert"])], "CARE"))
        for k in range(4):
            add(doc(f"labor-{day}-{k + 1}", f"Laborbefund intern {de(day)} ({k + 1})", "LB120103", day,
                    [f"CRP {rnd.randint(5, 240)} mg/l", f"Kreatinin {rnd.uniform(0.7, 2.4):.2f} mg/dl".replace(".", ",")]))
        if rnd.random() < 0.45:
            add(doc(f"roentgen-{day}", f"Röntgen Thorax {de(day)}", "DG020110", day, ["Infiltrat rechts basal"]))
        if rnd.random() < 0.3:
            add(doc(f"sono-{day}", f"Sonographie {de(day)}", "DG020111", day, ["Pleuraerguss rechts"]))
        for k in range(3):
            add(doc(f"medikation-{day}-{k + 1}", f"Medikationsdokumentation {de(day)} ({k + 1})", None, day,
                    ["Gabe laut Anordnung dokumentiert"], "CARE"))
    # Vorbefunde aus früheren Jahren, außerhalb des Zeitraums
    for k in range(420):
        day = (date(2023, 1, 9) + timedelta(days=rnd.randint(0, 1200))).isoformat()
        add(doc(f"vorbefund-{k + 1:03d}", f"Befunde extern {de(day)}", "AD020208", day, ["Vorbefund aus der Hausarztpraxis"]))
    # Unterlagen ohne Kopfzeile und Datum (schlechte Scans)
    for k in range(140):
        add(doc(f"scan-{k + 1:03d}", f"Scan ohne Kopfzeile ({k + 1})", None, None, [f"Seite {rnd.randint(1, 9)}"], "OTHER"))
    # Exakte Dubletten: dieselben Laborbefunde noch einmal per Fax
    originals = [d for d in docs if d["id"].startswith("labor-")]
    for k, original in enumerate(rnd.sample(originals, 250)):
        add({**original, "id": f"fax-{k + 1:03d}", "title": original["title"] + " (Fax)"})

    docs = docs[:LARGE_TOTAL]
    while len(docs) < LARGE_TOTAL:
        k = len(docs)
        day = rnd.choice(days)
        if k % 2:
            docs.append(doc(f"labor-nach-{k}", f"Laborbefund intern {de(day)} (Nachforderung)", "LB120103", day,
                            [f"Kalium {rnd.uniform(3.2, 5.6):.1f} mmol/l".replace(".", ",")]))
        else:
            docs.append(doc(f"vital-{k}", f"Vitalzeichenprotokoll {de(day)}", None, day, ["Werte im Verlauf"], "CARE"))

    first, rest = docs[:BATCH], docs[BATCH:]
    return {
        "number": "DRG-2026-300417", "displayName": "Kessler, Ruth · DRG · große Akte (3.000 Dokumente)",
        "order": {"profile": PROFILE, "orderType": "ERSTAUFTRAG", "period": {"from": stay[0], "to": stay[1]},
                  "questions": [
                      {"id": "01", "topic": "SEKUNDAERE_FEHLBELEGUNG",
                       "text": "War die stationäre Behandlung in vollem Umfang medizinisch notwendig?"},
                      {"id": "02", "topic": "KODIERPRUEFUNG", "text": "Ist die Hauptdiagnose korrekt kodiert?",
                       "codingScope": ["MAIN_DIAGNOSIS"]}],
                  "requestedDocuments": [request(c) for c in ("AD010103", "VL160106", "VL160105", "AD010106", "OP150103", "LB120103")],
                  "hospitalCoding": {"billedDrg": "SYN-E31", "mainDiagnosis": "J18.9",
                                     "secondaryDiagnoses": ["I50.13", "E11.90", "E86"], "procedures": ["8-930"]}},
        "documents": first, "later": [rest[i:i + BATCH] for i in range(0, len(rest), BATCH)],
    }


def cases() -> list[dict]:
    return [primary(), coding(), large()]
