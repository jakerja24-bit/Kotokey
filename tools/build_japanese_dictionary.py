"""Builds KotoKey's Japanese dictionary files from JMdict/KANJIDIC2/JMnedict (EDRDG, CC BY-SA 4.0).

Outputs (in OUT dir):
  ja_core.tsv        bundled: ~15k most common words
  ja_full.tsv.gz     pack: every JMdict entry
  kanji_core.tsv     bundled: Joyo + JLPT kanji
  kanji_full.tsv.gz  pack: every KANJIDIC2 character
  names.tsv.gz       pack: JMnedict names and places
Word line: reading \t surface \t cost \t pos \t flags \t gloss
"""
import gzip, math, re, sqlite3, sys, collections
sys.path.insert(0, sys.argv[3])
import wordfreq

DB, OUT = sys.argv[1], sys.argv[2]
MOZC, MOZC_BOUND = {}, {}
import glob
BOUND = set()
with open(sys.argv[4] + "/id.def", encoding="utf-8") as f:
    for row in f:
        i, name = row.split(" ", 1)
        if "接尾" in name or "接頭" in name or "非自立" in name: BOUND.add(i)
for path in sorted(glob.glob(sys.argv[4] + "/dictionary0*.txt")):
    with open(path, encoding="utf-8") as f:
        for row in f:
            r, lid, _, cost, surf = row.rstrip("\n").split("\t")[:5]
            key = (r, surf); cost = int(cost)
            table = MOZC_BOUND if lid in BOUND else MOZC
            if cost < table.get(key, 1 << 30): table[key] = cost
for key, cost in MOZC_BOUND.items():
    MOZC.setdefault(key, cost + 2000)   # suffix-only uses rank well behind free-standing words
print("mozc pairs", len(MOZC), file=sys.stderr)
c = sqlite3.connect(DB)
FREQ = wordfreq.get_frequency_dict('ja')

POS = [
    ("Godan verb - -aru special class", "v5aru"), ("Godan verb - Iku/Yuku special class", "v5ks"),
    ("Godan verb with 'bu' ending", "v5b"), ("Godan verb with 'gu' ending", "v5g"),
    ("Godan verb with 'ku' ending", "v5k"), ("Godan verb with 'mu' ending", "v5m"),
    ("Godan verb with 'nu' ending", "v5n"), ("Godan verb with 'ru' ending (irregular verb)", "v5ri"),
    ("Godan verb with 'ru' ending", "v5r"), ("Godan verb with 'su' ending", "v5s"),
    ("Godan verb with 'tsu' ending", "v5t"), ("Godan verb with 'u' ending (special class)", "v5us"),
    ("Godan verb with 'u' ending", "v5u"), ("Ichidan verb - kureru special class", "v1s"),
    ("Ichidan verb", "v1"), ("Kuru verb - special class", "vk"), ("suru verb - included", "vsi"),
    ("suru verb - special class", "vss"), ("noun or participle which takes the aux. verb suru", "vs"),
    ("adjective (keiyoushi) - yoi/ii class", "adjix"), ("adjective (keiyoushi)", "adji"),
    ("adjectival nouns or quasi-adjectives (keiyodoshi)", "adjna"),
    ("nouns which may take the genitive case particle 'no'", "adjno"),
    ("pre-noun adjectival (rentaishi)", "adjpn"), ("adverb taking the 'to' particle", "advto"),
    ("adverb (fukushi)", "adv"), ("auxiliary verb", "auxv"), ("auxiliary adjective", "auxadj"),
    ("auxiliary", "aux"), ("conjunction", "conj"), ("copula", "cop"), ("counter", "ctr"),
    ("expressions (phrases, clauses, etc.)", "exp"), ("interjection (kandoushi)", "int"),
    ("noun (common) (futsuumeishi)", "n"), ("noun, used as a prefix", "npref"),
    ("noun, used as a suffix", "nsuf"), ("numeric", "num"), ("particle", "prt"), ("pronoun", "pn"),
    ("prefix", "pref"), ("suffix", "suf"),
]
POS_MAP = dict(POS)
MISC = {"word usually written using kana alone": "uk", "slang": "sl", "colloquialism": "col",
        "Internet slang": "net", "male term or language": "male", "female term or language": "fem",
        "honorific or respectful (sonkeigo) language": "hon", "humble (kenjougo) language": "hum",
        "polite (teineigo) language": "pol", "idiomatic expression": "id", "vulgar expression or word": "vulg",
        "familiar language": "fam", "archaism": "arch", "obsolete term": "obs", "rare": "rare",
        "onomatopoeic or mimetic word": "on-mim", "literary or formal term": "form", "proverb": "prov",
        "yojijukugo": "yoji", "derogatory": "derog", "children's language": "child"}

def rows(sql, *a):
    return c.execute(sql, a).fetchall()

def group(sql):
    d = collections.defaultdict(list)
    for k, v in c.execute(sql):
        d[k].append(v)
    return d

print("loading", file=sys.stderr)
kanji = collections.defaultdict(list)   # idseq -> [(id,text)]
for i, s, t in c.execute("select ID, idseq, text from Kanji order by ID"):
    kanji[s].append((i, t))
kana = collections.defaultdict(list)
for i, s, t, nk in c.execute("select ID, idseq, text, nokanji from Kana order by ID"):
    kana[s].append((i, t, nk))
kjp, knp = group("select kid, text from KJP"), group("select kid, text from KNP")
kji, kni = group("select kid, text from KJI"), group("select kid, text from KNI")
knr = group("select kid, text from KNR")
senses = collections.defaultdict(list)
for i, s in c.execute("select ID, idseq from Sense order by ID"):
    senses[s].append(i)
gloss, pos, misc = group("select sid, text from SenseGloss"), group("select sid, text from pos"), group("select sid, text from misc")
stagk, stagr = group("select sid, text from stagk"), group("select sid, text from stagr")

def prio_rank(tags):
    """Lower is more common. None when the form carries no priority tag."""
    if not tags: return None
    best = 99
    for t in tags:
        if t.startswith("nf"): best = min(best, int(t[2:]))
        elif t in ("news1", "ichi1", "spec1", "gai1"): best = min(best, 24)
        elif t in ("news2", "ichi2", "spec2", "gai2"): best = min(best, 40)
    return best

def clean(t):
    return t.replace("\t", " ").replace("\n", " ").strip()

def entry_info(seq):
    ps, ms, gl = [], [], []
    for sid in senses[seq]:
        for p in pos.get(sid, []):
            code = POS_MAP.get(p)
            if code and code not in ps: ps.append(code)
        for m in misc.get(sid, []):
            code = MISC.get(m)
            if code and code not in ms: ms.append(code)
        g = [clean(x) for x in gloss.get(sid, [])][:3]
        if g: gl.append("; ".join(g))
    text = " / ".join(gl[:3])
    if len(text) > 110: text = text[:107].rstrip() + "…"
    return ",".join(ps[:4]), ",".join(ms[:4]), text

def cost_of(freq, rank, common):
    if freq > 0:
        base = -math.log10(freq)        # 1.3 (の) .. ~8
    else:
        base = 8.5
    if rank is not None: base = min(base, 4.0 + rank * 0.08)
    if not common: base += 1.0
    return max(1, min(255, int(round(base * 20))))

lines = []   # (cost, line, seq, common)
for seq in senses:
    ps, ms, gl = entry_info(seq)
    if not gl: continue
    uk = "uk" in ms.split(",")
    kforms = [(i, t) for i, t in kanji.get(seq, []) if "oK" not in kji.get(i, []) and "iK" not in kji.get(i, [])]
    rforms = [(i, t, nk) for i, t, nk in kana.get(seq, []) if "ok" not in kni.get(i, []) and "ik" not in kni.get(i, [])]
    entry_common = any(kjp.get(i) for i, _ in kforms) or any(knp.get(i) for i, _, _ in rforms)
    for ri, rt, nk in rforms:
        rrank = prio_rank(knp.get(ri))
        restrict = knr.get(ri, [])
        targets = [] if nk else [(ki, kt) for ki, kt in kforms if not restrict or kt in restrict]
        for ki, kt in targets:
            rank = prio_rank(kjp.get(ki))
            f = FREQ.get(kt, 0.0)
            common = rank is not None
            cost = cost_of(f, rank, common)
            if uk: cost += 15
            lines.append((cost, f"{rt}\t{kt}\t{cost}\t{ps}\t{ms}\t{gl}", seq, common or entry_common and kforms[0][1] == kt))
        if nk or uk or not targets:
            f = FREQ.get(rt, 0.0)
            cost = cost_of(f, rrank, rrank is not None)
            lines.append((cost, f"{rt}\t{rt}\t{cost}\t{ps}\t{ms}\t{gl}", seq, rrank is not None))

# A written form with several readings (上: うえ/かみ/じょう) shares one corpus frequency.
# Give it to the best-ranked reading and push the others back by how much rarer JMdict says they are.
def reading_rank(seq, r, k):
    rp = prio_rank(knp.get(next((i for i, t, _ in kana[seq] if t == r), -1)))
    kp = prio_rank(kjp.get(next((i for i, t in kanji[seq] if t == k), -1)))
    ranks = [x for x in (rp, kp) if x is not None]
    return max(ranks) if ranks else 99
best_rank = {}
for cost, line, seq, common in lines:
    r, k = line.split("\t")[:2]
    if r == k: continue
    rr = reading_rank(seq, r, k)
    best_rank[k] = min(best_rank.get(k, 999), rr)
adjusted = []
for cost, line, seq, common in lines:
    parts = line.split("\t")
    if parts[0] != parts[1]:
        rr = reading_rank(seq, parts[0], parts[1])
        gap = rr - best_rank[parts[1]]
        if gap > 0:
            cost = cost + 20 + int(gap * 1.5)
            parts[2] = str(cost)
            line = "\t".join(parts)
    adjusted.append((cost, line, seq, common))
lines = adjusted
# Where Mozc's open-source dictionary (IPAdic-based) knows the reading/word pair, its
# conversion cost is a better single-word ranking than corpus frequency: use it.
ranked = []
for cost, line, seq, common in lines:
    parts = line.split("\t")
    m = MOZC.get((parts[0], parts[1]))
    cost = m // 10 if m is not None else min(1500, 200 + cost * 4)
    parts[2] = str(cost)
    ranked.append((cost, "\t".join(parts), seq, common))
lines = ranked
lines.sort(key=lambda x: (x[0], x[1]))
seen = set(); uniq = []
for item in lines:
    key = tuple(item[1].split("\t")[:2]) + (item[2],)
    if key in seen: continue
    seen.add(key); uniq.append(item)
print("all lines", len(uniq), file=sys.stderr)

# Core: the 15k most common entries (all their forms).
order = []
seen_seq = set()
for cost, line, seq, common in uniq:
    if common and seq not in seen_seq:
        seen_seq.add(seq); order.append(seq)
core_seq = set(order[:15000])
core = [l for cost, l, seq, common in uniq if seq in core_seq]
with open(f"{OUT}/ja_core.tsv", "w", encoding="utf-8") as f:
    f.write("# KotoKey core Japanese dictionary. Derived from JMdict (EDRDG), CC BY-SA 4.0.\n")
    f.write("\n".join(sorted(core)) + "\n")
with gzip.open(f"{OUT}/ja_full.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as f:
    f.write("# KotoKey complete Japanese dictionary. Derived from JMdict (EDRDG), CC BY-SA 4.0.\n")
    f.write("\n".join(sorted(l for _, l, _, _ in uniq)) + "\n")
print("core entries", len(core_seq), "core lines", len(core), file=sys.stderr)

# Kanji
reads = collections.defaultdict(lambda: ([], [], []))
for cid, rtype, val in c.execute("select g.cid, r.r_type, r.value from reading r join rm_group g on g.ID=r.gid"):
    if rtype == "ja_on": reads[cid][0].append(val)
    elif rtype == "ja_kun": reads[cid][1].append(val)
for cid, val, lang in c.execute("select g.cid, m.value, m.m_lang from meaning m join rm_group g on g.ID=m.gid"):
    if not lang or lang == "en": reads[cid][2].append(val)
krows = []
for cid, lit, strokes, grade, freq, jlpt in c.execute("select ID, literal, stroke_count, grade, freq, jlpt from character"):
    on, kun, mean = reads[cid]
    line = "\t".join([lit, str(strokes or ""), grade or "", jlpt or "", freq or "",
                      "、".join(on[:6]), "、".join(kun[:8]), "; ".join(mean[:5])])
    krows.append((grade, jlpt, line))
kcore = [l for g, j, l in krows if (g and int(g) <= 8) or j]
with open(f"{OUT}/kanji_core.tsv", "w", encoding="utf-8") as f:
    f.write("# kanji strokes grade jlpt(old 1-4) freq on kun meanings. KANJIDIC2 (EDRDG), CC BY-SA 4.0.\n")
    f.write("\n".join(kcore) + "\n")
with gzip.open(f"{OUT}/kanji_full.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as f:
    f.write("# kanji strokes grade jlpt(old 1-4) freq on kun meanings. KANJIDIC2 (EDRDG), CC BY-SA 4.0.\n")
    f.write("\n".join(l for _, _, l in krows) + "\n")
print("kanji core", len(kcore), "all", len(krows), file=sys.stderr)

# Names: reading \t surface \t 200 \t name-type \t \t gloss  (same shape as words)
nk = collections.defaultdict(list)
for s, t in c.execute("select idseq, text from NEKanji"): nk[s].append(t)
nr = collections.defaultdict(list)
for s, t in c.execute("select idseq, text from NEKana"): nr[s].append(t)
ntype = {}
for s, t in c.execute("select n.idseq, t.text from NETranslation n join NETransType t on t.tid=n.ID"):
    ntype.setdefault(s, t)
ngl = {}
for s, t in c.execute("select n.idseq, g.text from NETranslation n join NETransGloss g on g.tid=n.ID"):
    ngl.setdefault(s, clean(t))
TYPE = {"surname": "surname", "place name": "place", "given name or forename, gender not specified": "given",
        "female given name or forename": "given-f", "male given name or forename": "given-m",
        "railway station": "station", "company name": "company", "full name of a particular person": "person",
        "product name": "product", "organization name": "org", "work of art, literature, music, etc. name": "work"}
nlines = []
for s in nr:
    tp = TYPE.get(ntype.get(s, ""), "name")
    if tp in ("person", "product", "work"): continue
    for r in nr[s][:2]:
        for k in (nk.get(s) or [r])[:2]:
            nlines.append(f"{r}\t{k}\t200\tname\t{tp}\t{ngl.get(s, '')[:60]}")
nlines.sort()
with gzip.open(f"{OUT}/names.tsv.gz", "wt", encoding="utf-8", compresslevel=9) as f:
    f.write("# KotoKey names & places. Derived from JMnedict (EDRDG), CC BY-SA 4.0.\n")
    f.write("\n".join(nlines) + "\n")
print("names", len(nlines), file=sys.stderr)
