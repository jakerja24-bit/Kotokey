"""
Translate the dev and held-out sets with candidate offline models and write a report.

Runs on GitHub Actions (CPU) via .github/workflows/translation-eval.yml, because model
downloads are not possible from the development sandbox. The LLM prompt is built from
app/src/main/assets/translation_prompt.json exactly as the app builds it
(TranslationPrompt.java), so the results reflect what the phone would produce.

Usage: python eval_models.py --models qwen1.5b,qwen3b,fugumt --out results
"""
import argparse, json, os, re, time, unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
PROMPT = json.load(open(os.path.join(HERE, "../../app/src/main/assets/translation_prompt.json"), encoding="utf-8"))

MODELS = {
    "qwen1.5b": ("llm", "Qwen/Qwen2.5-1.5B-Instruct"),   # ships as an optional on-device pack (LiteRT-LM)
    "qwen3b":   ("llm", "Qwen/Qwen2.5-3B-Instruct"),     # reference: is a bigger model worth it?
    "fugumt":   ("mt",  "staka/fugumt-en-ja"),           # dedicated EN→JA translation model (Marian)
    "tinyswallow": ("llm", "SakanaAI/TinySwallow-1.5B-Instruct"),        # Japanese-specialised, Qwen2.5 architecture
    "sarashina1b": ("llm", "sbintuitions/sarashina2.2-1b-instruct-v0.1"), # Japanese-specialised 1B
}


def en_ja_prompt(text, style):
    s = PROMPT["styles"].get(style, PROMPT["styles"]["masculine"])
    lines = ["You translate English text messages into Japanese.", ""]
    lines += ["- " + r for r in PROMPT["en_ja_rules"]]
    lines += ["", "Style: " + s["desc"], "", "Examples:"]
    for en, ja in s["examples"]:
        lines += ["English: " + en, "Japanese: " + ja, ""]
    lines += ["English: " + text.strip(), "Japanese:"]
    return "\n".join(lines)


def ja_en_prompt(text):
    lines = ["You translate Japanese text messages into English.", ""]
    lines += ["- " + r for r in PROMPT["ja_en_rules"]]
    lines += ["", "Examples:"]
    for ja, en in PROMPT["ja_en_examples"]:
        lines += ["Japanese: " + ja, "English: " + en, ""]
    lines += ["Japanese: " + text.strip(), "English:"]
    return "\n".join(lines)


META = re.compile(r"(?i)here'?s the translation|here is the translation|please provide|provide the (japanese|english)|translat(e|ion|ing)|i need more context|let me know|翻訳")


def ja_zero_en_ja(text, style):
    """Variant "ja0": Japanese instruction, no examples (small models copy examples)."""
    lines = list(PROMPT["ja_instruction_en_ja"])
    lines += ["- 文体：" + PROMPT["ja_style"].get(style, PROMPT["ja_style"]["masculine"]), "", "英語：" + text.strip()]
    return "\n".join(lines)


def ja_zero_ja_en(text):
    return "\n".join(PROMPT["ja_instruction_ja_en"] + ["", "日本語：" + text.strip()])


def chat_messages(text, style, to_ja):
    """Variant "chat": rules as the system message, examples as earlier turns."""
    if to_ja:
        s = PROMPT["styles"].get(style, PROMPT["styles"]["masculine"])
        system = "You translate English text messages into Japanese.\n" + "\n".join("- " + r for r in PROMPT["en_ja_rules"]) + "\nStyle: " + s["desc"]
        examples = s["examples"]
    else:
        system = "You translate Japanese text messages into English.\n" + "\n".join("- " + r for r in PROMPT["ja_en_rules"])
        examples = PROMPT["ja_en_examples"]
    msgs = [{"role": "system", "content": system}]
    for a, b in examples:
        msgs += [{"role": "user", "content": a}, {"role": "assistant", "content": b}]
    msgs.append({"role": "user", "content": text.strip()})
    return msgs


def _norm(t):
    return re.sub(r"[\s。、！？!?.,]", "", t)


EXAMPLES = {}   # normalised example answer -> example inputs
for _a, _b in [p for st in PROMPT["styles"].values() for p in st["examples"]] + list(PROMPT["ja_en_examples"]):
    EXAMPLES.setdefault(_norm(_b), []).append(_a)


SMALL_WORDS = set("i im ive id ill me my you u ya your youre we it its is are am was be do did does the a an to of and so about that this lets let just really oh ok".split())


def main_words(t):
    return [w for w in re.split(r"[^a-z0-9]+", re.sub(r"['’]", "", t.lower())) if w and w not in SMALL_WORDS]


def same_message(example, src):
    """Mirror of TranslationPrompt.sameMessage()."""
    if re.search(r"[\u3040-\u9fff]", src):
        return similarity(example, src) >= 0.6
    want, have = main_words(example), main_words(src)
    if not want:
        return similarity(example, src) >= 0.8
    found = sum(1 for w in want if any(h == w or (len(h) >= 3 and len(w) >= 3 and (h.startswith(w) or w.startswith(h))) for h in have))
    return found * 4 >= len(want) * 3


def similarity(a, b):
    """Mirror of TranslationPrompt.similarity(): shared letter pairs, 0-1."""
    strip = lambda t: re.sub(r"[\s!-/:-@\[-`{-~。、！？’‘]", "", t.lower())
    x, y = strip(a), strip(b)
    if len(x) < 2 or len(y) < 2:
        return 1.0 if x == y else 0.0
    pairs = {}
    for i in range(len(x) - 1):
        pairs[x[i:i + 2]] = pairs.get(x[i:i + 2], 0) + 1
    shared = 0
    for i in range(len(y) - 1):
        if pairs.get(y[i:i + 2], 0) > 0:
            shared += 1
            pairs[y[i:i + 2]] -= 1
    return 2.0 * shared / (len(x) - 1 + len(y) - 1)


def accept(out, src, to_ja):
    """Mirror of the app's checks on a model answer (TranslationPrompt.clean + copiedExample)."""
    if not out:
        return False
    has_ja = bool(re.search(r"[\u3040-\u30ff\u4e00-\u9fff]", out))
    if to_ja and not has_ja:
        return False
    if not to_ja and re.search(r"[\u3040-\u30ff]", out):
        return False
    if META.search(out.split("\n")[0]) and not META.search(src):
        return False
    n = len(src.strip())
    if n > 20 and len(out) < n * (0.18 if to_ja else 0.6):
        return False
    if len(out) > n * (3 if to_ja else 6) + 40:
        return False
    inputs = EXAMPLES.get(_norm(out))
    if inputs and not any(same_message(i, src) for i in inputs):
        return False
    if invents_numbers(out, src):
        return False
    return True


NUMBER_WORDS = re.compile(r"(?i)\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|hundred|thousand|million|half|dozen|couple)\b|[一二三四五六七八九十百千万半]")


def invents_numbers(out, src):
    """Mirror of TranslationPrompt.inventsNumbers(): a digit in the answer that the source never had."""
    to_ascii = lambda t: t.translate(str.maketrans("０１２３４５６７８９", "0123456789"))
    src_numbers = set(re.findall(r"\d+", to_ascii(src)))
    if NUMBER_WORDS.search(src):
        return False
    return any(n not in src_numbers for n in re.findall(r"\d+", to_ascii(out)))


def policy(to_ja):
    return PROMPT["app_policy"]["en_ja" if to_ja else "ja_en"]


def build(variant, text, style, to_ja):
    """Messages for a prompt variant: v1 (few-shot in one message), ja0, chat."""
    if variant == "chat":
        return chat_messages(text, style, to_ja)
    if variant == "ja0":
        return [{"role": "user", "content": ja_zero_en_ja(text, style) if to_ja else ja_zero_ja_en(text)}]
    return [{"role": "user", "content": en_ja_prompt(text, style) if to_ja else ja_en_prompt(text)}]


SENTENCE = re.compile(r"[^。！？!?.\n]+[。！？!?.:：]*\s*|[。！？!?.\n]+\s*")
PICTO = re.compile("[\U0001F000-\U0001FAFF\u2600-\u27BF\u2B00-\u2BFF][\uFE0F\u200D\U0001F3FB-\U0001F3FF]*")


def drop_meta_sentences(text):
    out, first = [], True
    for piece in SENTENCE.findall(text):
        if not first and META.search(piece):
            continue
        if piece.strip():
            first = False
        out.append(piece)
    return "".join(out).strip()


def drop_invented_emojis(out, src):
    kept = PICTO.sub(lambda m: m.group() if m.group()[0] in src else "", out)
    return re.sub(r" +([.!?,。！？、])", r"\1", re.sub(r"[ \t]{2,}", " ", kept)).strip() if kept != out else out


def clean(out, src=""):
    """Mirror of TranslationPrompt.clean(): first answer only, no labels, quotes, chatter or invented emojis."""
    about = bool(META.search(src)) or "訳" in src
    out = re.sub(r"(?m)\s*[(（](Translation|訳)[:：].*$", "", out.strip()).strip()
    first_line = out.split("\n")[0]
    m = SENTENCE.match(first_line)
    first = m.group() if m else first_line
    if not about and (META.search(first) or (re.search(r"[:：]\s*$", first_line) and META.search(first_line))):
        lines = [l for l in out.split("\n")[1:] if l.strip()]
        out = lines[0] if lines else ""
    if not about:
        out = drop_meta_sentences(out)
    out = re.split(r"\n\s*(English|Japanese)\s*:", out)[0]
    out = re.sub(r"^(\*\*)?(Japanese|English|日本語|英語|訳)(\*\*)?\s*[:：]\s*(\*\*)?\s*", "", out).strip()
    out = out.replace("**", "").replace("__", "").strip("「」\"' “”")
    out = drop_invented_emojis(out, src) if src else out
    return out.strip("「」\"' “”")


EMOJI = re.compile("[\U0001F300-\U0001FAFF\u2600-\u27BF\u2764\uFE0F]")
FEMININE = ["かしら", "のよ", "わよ", "だわ", "てよ", "あたし"]
HAN_ONLY_SIMPLIFIED = set("们这个说时们对会过还没发现问题经让给东车门开关见长电话爱觉认识学习")


def checks(src, out, to_ja, style):
    notes = []
    if to_ja:
        if not re.search(r"[\u3040-\u30ff\u4e00-\u9fff]", out): notes.append("no-japanese")
        firsts = re.findall(r"(?:^|[。！？\n])\s*(俺は|私は|僕は|あなたは|君は)", out)
        if len(firsts) >= 2: notes.append("repeated-pronoun-subject")
        if style in ("masculine", "neutral", "polite", "formal", None) and any(f in out for f in FEMININE): notes.append("feminine")
        if any(ch in HAN_ONLY_SIMPLIFIED for ch in out): notes.append("chinese-characters")
        if re.search(r"[A-Za-z]{4,}", out) and not re.search(r"[A-Za-z]{4,}", src.replace("lol", "")): notes.append("leftover-english")
    if sorted(EMOJI.findall(src)) != sorted(EMOJI.findall(out)): notes.append("emoji-changed")
    return notes


def load_llm(name):
    from transformers import AutoModelForCausalLM, AutoTokenizer
    import torch
    tok = AutoTokenizer.from_pretrained(name)
    model = AutoModelForCausalLM.from_pretrained(name, torch_dtype=torch.bfloat16, trust_remote_code=False)
    model.eval()

    def run(msgs):
        ids = tok.apply_chat_template(msgs, add_generation_prompt=True, return_tensors="pt")
        with torch.no_grad():
            gen = model.generate(ids, max_new_tokens=200, do_sample=False, repetition_penalty=1.05)
        return tok.decode(gen[0][ids.shape[1]:], skip_special_tokens=True)
    return run


def load_mt(name):
    from transformers import MarianMTModel, MarianTokenizer
    tok = MarianTokenizer.from_pretrained(name)
    model = MarianMTModel.from_pretrained(name)

    def run(text):
        batch = tok([text], return_tensors="pt")
        return tok.decode(model.generate(**batch, max_new_tokens=200)[0], skip_special_tokens=True)
    return run


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", default="qwen1.5b,qwen3b,fugumt")
    ap.add_argument("--out", default="results")
    ap.add_argument("--sets", default="dev_en_ja,heldout_en_ja,dev_ja_en,heldout_ja_en")
    ap.add_argument("--prompts", default="v1")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    sets = {}
    for name in a.sets.split(","):
        sets[name] = json.load(open(os.path.join(HERE, name + ".json"), encoding="utf-8"))["items"]
    results = {}
    for key in [k for k in a.models.split(",") if k and k != "none"]:
        kind, hf = MODELS[key]
        run = load_llm(hf) if kind == "llm" else load_mt(hf)
        for variant in a.prompts.split(","):
          rkey = key if variant == "v1" else key + "/" + variant
          results[rkey] = {}
          for set_name, items in sets.items():
              to_ja = set_name.endswith("en_ja")
              if kind == "mt" and not to_ja: continue
              rows = []
              for it in items:
                  src = it["en"] if to_ja else it["ja"]
                  style = it.get("style", "masculine")
                  t0 = time.time()
                  if kind == "mt": raw = run(src)
                  else: raw = run(build(variant, src, style, to_ja))
                  out = clean(raw, src)
                  rows.append({"id": it["id"], "cat": it.get("cat", ""), "style": style if to_ja else "",
                               "src": src, "ref": it["ref"], "out": out, "raw": raw,
                               "seconds": round(time.time() - t0, 1), "flags": checks(src, out, to_ja, style)})
                  print(rkey, it["id"], out.replace("\n", " "), rows[-1]["flags"], flush=True)
              results[rkey][set_name] = rows
        json.dump(results, open(os.path.join(a.out, "results.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)

    with open(os.path.join(a.out, "report.md"), "w", encoding="utf-8") as f:
        for key, by_set in results.items():
            f.write(f"## {key} ({MODELS[key.split('/')[0]][1]})\n\n")
            for set_name, rows in by_set.items():
                flagged = sum(1 for r in rows if r["flags"])
                f.write(f"### {set_name}: {flagged}/{len(rows)} flagged by automatic checks\n\n")
                for r in rows:
                    f.write(f"- **{r['id']}** [{r['cat']}{'/' + r['style'] if r['style'] else ''}] {r['src']}\n"
                            f"  - out: {r['out']}  {'⚠ ' + ', '.join(r['flags']) if r['flags'] else ''}\n"
                            f"  - ref: {r['ref']}\n")
                f.write("\n")


if __name__ == "__main__":
    main()
