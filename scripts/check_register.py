"""Prüft, dass jeder Nachweis im Anforderungsregister existiert.

Nachweise stehen in der Spalte „Nachweis“ in Backticks: `Klasse.methode` für einen Test (Java unter backend/src/test,
TypeScript-Specs unter frontend), sonst ein Pfad relativ zum Repository. Ein umbenannter Test oder eine verschobene
Datei lässt die CI scheitern, damit das Register nicht unbemerkt veraltet.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REGISTER = ROOT / "docs" / "sicherheit" / "anforderungsregister.md"
TICK = re.compile(r"`([^`]+)`")
TEST = re.compile(r"^([A-Z][A-Za-z0-9]*Test)\.([a-z][A-Za-z0-9]*)$")


def java_tests() -> dict[str, str]:
    out = {}
    for f in (ROOT / "backend" / "src" / "test").rglob("*Test.java"):
        out[f.stem] = f.read_text(encoding="utf-8")
    return out


def main() -> int:
    tests = java_tests()
    errors, checked = [], 0
    for line in REGISTER.read_text(encoding="utf-8").splitlines():
        cells = [c.strip() for c in line.split("|")]
        # Registerzeilen: | ID | Quelle | Anforderung | Zuständig | Umsetzung | Nachweis | Stand |
        if len(cells) < 9 or not re.match(r"^[A-Z]{2}-\d{2}$", cells[1]):
            continue
        for ref in TICK.findall(cells[6]):
            checked += 1
            m = TEST.match(ref)
            if m:
                source = tests.get(m.group(1))
                if source is None:
                    errors.append(f"{cells[1]}: Testklasse {m.group(1)} fehlt")
                elif not re.search(r"\bvoid\s+" + re.escape(m.group(2)) + r"\s*\(", source):
                    errors.append(f"{cells[1]}: Testmethode {ref} fehlt")
            elif not (ROOT / ref).exists():
                errors.append(f"{cells[1]}: Datei {ref} fehlt")
    if checked == 0:
        errors.append("Keine Nachweise gefunden – Tabellenformat geändert?")
    print("\n".join(errors) or f"register: {checked} Nachweise vorhanden")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
