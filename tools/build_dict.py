#!/usr/bin/env python3
"""Builds app/src/main/assets/oewn.db from Open English WordNet 2025+ (CC BY 4.0).

Run: python3 -I tools/build_dict.py   (stdlib only; idempotent)

Schema (DB_SCHEMA_VERSION 1), designed for: one indexed lookup by key, then one query for senses.
  meta(k, v)
  entry(id INTEGER PK, lemma TEXT original case, pos INTEGER 0..3 = n v a r, pron TEXT)
        pron: "US:ipa" / "GB:ipa" / ":ipa" (no variety) joined by \\x1f
  key(k TEXT, entry INTEGER, form INTEGER, PRIMARY KEY(k, entry)) WITHOUT ROWID
        k = lowercase lemma or inflected form; form=1 when k came from <Form>
  synset(id INTEGER PK, def TEXT, ex TEXT, labels TEXT, members TEXT)   (lists joined by \\x1f)
        members = display lemmas of ALL members ('' for single-member synsets)
  sense(entry INTEGER, rank INTEGER, synset INTEGER, labels TEXT, ant TEXT, PRIMARY KEY(entry, rank)) WITHOUT ROWID
        labels = sense-level labels (spelling variants), ant = antonym lemmas
"""
import gzip, hashlib, os, sqlite3, sys, time, urllib.request
import xml.etree.ElementTree as ET

URL = "https://github.com/globalwordnet/english-wordnet/releases/download/2025-edition/english-wordnet-2025-plus.xml.gz"
SHA256 = "31f4af16c54b532fd5484d4cc33aee588a31bb5b70683ae8197842fde5b586bc"
OEWN_VERSION = "2025+"
DB_SCHEMA_VERSION = 1
LICENSE = "Open English WordNet 2025+, CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/), https://github.com/globalwordnet/english-wordnet"

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "tools", "cache", os.path.basename(URL))
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "oewn.db")
SEP = "\x1f"
POS = {"n": 0, "v": 1, "a": 2, "s": 2, "r": 3}

DOMAIN_RENAME = {"United Kingdom": "Britain", "United States": "US"}
EXEMPLIFY_LABEL = {  # synset-level "exemplifies" targets worth showing
    "disparagement": "disparaging", "colloquialism": "informal", "slang": "slang", "archaism": "archaic",
    "obscenity": "vulgar", "ethnic slur": "offensive", "euphemism": "euphemism", "Yiddish": "Yiddish",
    "trademark": "trademark", "trade name": "trademark", "dialect": "regional", "regionalism": "regional",
    "French": "French",
}
SPELLING = ["british_spelling", "american_spelling", "canadian_spelling", "australian_spelling"]
SPELLING_LABEL = {"british_spelling": "British spelling", "american_spelling": "American spelling",
                  "canadian_spelling": "Canadian spelling", "australian_spelling": "Australian spelling"}
MAX_LABELS = 3


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def ensure_source():
    if not os.path.exists(CACHE):
        os.makedirs(os.path.dirname(CACHE), exist_ok=True)
        print("downloading", URL)
        tmp = CACHE + ".part"
        urllib.request.urlretrieve(URL, tmp)
        os.replace(tmp, CACHE)
    got = sha256(CACHE)
    if got != SHA256:
        sys.exit(f"sha256 mismatch for {CACHE}: {got} != {SHA256}")


def main():
    t0 = time.time()
    ensure_source()
    entries = {}        # (lemma, pos) -> dict(lemma,pos,pron[list],forms set,senses[list of (synset_id, sense_ids,...)])
    entry_lemma = {}    # xml entry id -> display lemma
    sense_lemma = {}    # sense id -> display lemma
    pending = []        # (entry_key, sense_index, antonym sense ids, spelling keys)
    synsets = {}        # xml synset id -> (definition, examples, members, domain targets, exemplify targets)

    for _, el in ET.iterparse(gzip.open(CACHE)):
        tag = el.tag
        if tag == "LexicalEntry":
            lem = el.find("Lemma")
            lemma = lem.get("writtenForm")
            pos = POS[lem.get("partOfSpeech")]
            entry_lemma[el.get("id")] = lemma
            e = entries.setdefault((lemma, pos), {"pron": [], "forms": set(), "senses": []})
            for p in lem.findall("Pronunciation"):
                item = (p.get("variety") or "", (p.text or "").strip())
                if item[1] and item not in e["pron"]:
                    e["pron"].append(item)
            for f in el.findall("Form"):
                e["forms"].add(f.get("writtenForm"))
            for s in el.findall("Sense"):
                sense_lemma[s.get("id")] = lemma
                ants, spell = [], []
                for r in s.findall("SenseRelation"):
                    rt = r.get("relType")
                    if rt == "antonym":
                        ants.append(r.get("target"))
                    elif rt == "exemplifies":
                        t = r.get("target")
                        for sp in SPELLING:
                            if t.startswith("oewn-" + sp + "__"):
                                spell.append(sp)
                e["senses"].append([s.get("synset"), ants, spell])
            el.clear()
        elif tag == "Synset":
            d = el.find("Definition")
            dom, exm = [], []
            for r in el.findall("SynsetRelation"):
                rt = r.get("relType")
                if rt in ("domain_topic", "domain_region"):
                    dom.append(r.get("target"))
                elif rt == "exemplifies":
                    exm.append(r.get("target"))
            synsets[el.get("id")] = (
                (d.text or "").strip() if d is not None else "",
                [x.text.strip() for x in el.findall("Example") if x.text and x.text.strip()],
                (el.get("members") or "").split(), dom, exm)
            el.clear()
    print(f"parsed in {time.time()-t0:.0f}s: {len(entries)} entries, {len(synsets)} synsets")

    def first_lemma(sid):
        m = synsets[sid][2]
        return entry_lemma[m[0]] if m else None

    if os.path.exists(OUT):
        os.remove(OUT)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    db = sqlite3.connect(OUT)
    db.executescript("""
    PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA page_size=4096;
    CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT NOT NULL) WITHOUT ROWID;
    CREATE TABLE entry(id INTEGER PRIMARY KEY, lemma TEXT NOT NULL, pos INTEGER NOT NULL, pron TEXT NOT NULL);
    CREATE TABLE key(k TEXT NOT NULL, entry INTEGER NOT NULL, form INTEGER NOT NULL, PRIMARY KEY(k, entry)) WITHOUT ROWID;
    CREATE TABLE synset(id INTEGER PRIMARY KEY, def TEXT NOT NULL, ex TEXT NOT NULL, labels TEXT NOT NULL, members TEXT NOT NULL);
    CREATE TABLE sense(entry INTEGER NOT NULL, rank INTEGER NOT NULL, synset INTEGER NOT NULL,
                       labels TEXT NOT NULL, ant TEXT NOT NULL, PRIMARY KEY(entry, rank)) WITHOUT ROWID;
    """)
    # synsets: only those referenced by a sense
    used = sorted({s[0] for e in entries.values() for s in e["senses"]})
    num = {sid: i + 1 for i, sid in enumerate(used)}
    rows = []
    for sid in used:
        d, ex, members, dom, exm = synsets[sid]
        labels = []
        for t in dom + exm:
            if t not in synsets:
                continue
            name = first_lemma(t)
            if not name:
                continue
            if t in exm:
                name = EXEMPLIFY_LABEL.get(name)
                if not name:
                    continue
            else:
                name = DOMAIN_RENAME.get(name, name)
            if name not in labels:
                labels.append(name)
        mem = [entry_lemma[m] for m in members] if len(members) > 1 else []
        rows.append((num[sid], d, SEP.join(ex), SEP.join(labels[:MAX_LABELS]), SEP.join(mem)))
    db.executemany("INSERT INTO synset VALUES(?,?,?,?,?)", rows)

    erows, krows, srows = [], set(), []
    for i, ((lemma, pos), e) in enumerate(sorted(entries.items(), key=lambda kv: (kv[0][0].lower(), kv[0][0], kv[0][1])), 1):
        pron = SEP.join(f"{v}:{ipa}" for v, ipa in sorted(e["pron"], key=lambda p: p[0] != "US"))
        erows.append((i, lemma, pos, pron))
        krows.add((lemma.lower(), i, 0))
        for f in e["forms"]:
            if f.lower() != lemma.lower():
                krows.add((f.lower(), i, 1))
        for rank, (sid, ants, spell) in enumerate(e["senses"]):
            ant = []
            for a in ants:
                n = sense_lemma.get(a)
                if n and n not in ant:
                    ant.append(n)
            lab = ""
            if spell:
                lab = SPELLING_LABEL[sorted(spell, key=SPELLING.index)[0]]
            srows.append((i, rank, num[sid], lab, SEP.join(ant)))
    # a lemma-key must beat a form-key row of the same entry
    best = {}
    for k, en, f in krows:
        if (k, en) not in best or f < best[(k, en)]:
            best[(k, en)] = f
    db.executemany("INSERT INTO entry VALUES(?,?,?,?)", erows)
    db.executemany("INSERT INTO key VALUES(?,?,?)", [(k, en, f) for (k, en), f in best.items()])
    db.executemany("INSERT INTO sense VALUES(?,?,?,?,?)", srows)
    db.executemany("INSERT INTO meta VALUES(?,?)", [
        ("oewn_version", OEWN_VERSION), ("schema_version", str(DB_SCHEMA_VERSION)), ("license", LICENSE)])
    db.commit()
    counts = {t: db.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in ("entry", "key", "synset", "sense")}
    db.execute("VACUUM")
    db.close()
    print(counts)
    print(f"{OUT}: {os.path.getsize(OUT)/1e6:.1f} MB, total {time.time()-t0:.0f}s")


if __name__ == "__main__":
    main()
