"""
Run the dev and held-out sets through a converted .litertlm file with the LiteRT-LM Python
runtime, using the app's prompt (same builder as eval_models.py). This measures the file the
phone downloads, after quantisation, not the original model.

Usage: python run_litertlm_eval.py <model.litertlm> <out_dir>
"""
import json, os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "translation_eval"))
import eval_models as E
import litert_lm

model_path, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
engine = litert_lm.Engine(model_path, max_num_tokens=2048)


def text_of(m):
    c = m.get("content") if hasattr(m, "get") else None
    if isinstance(c, str):
        return c
    if isinstance(c, list):
        return "".join(x.get("text", "") for x in c if isinstance(x, dict))
    return str(m)


def run(prompt):
    conv = engine.create_conversation(sampler_config=litert_lm.SamplerConfig(top_k=1, top_p=1.0, temperature=0.1))
    try:  # runtime 0.11 (the app's) has no per-message output cap; the 2048-token KV cache bounds it
        return text_of(conv.send_message(prompt))
    finally:
        close = getattr(conv, "close", None) or getattr(conv, "__exit__", None)
        if close:
            try:
                close() if close.__name__ == "close" else close(None, None, None)
            except Exception:
                pass


rows_all = {}
SETS = (sys.argv[3] if len(sys.argv) > 3 else "dev_en_ja,heldout_en_ja,dev_ja_en,heldout_ja_en").split(",")
for set_name in SETS:
    items = json.load(open(os.path.join(E.HERE, set_name + ".json"), encoding="utf-8"))["items"]
    to_ja = set_name.endswith("en_ja")
    rows = []
    for it in items:
        src = it["en"] if to_ja else it["ja"]
        style = it.get("style", "masculine")
        t0 = time.time()
        # The app's policy: try each prompt format in order until an answer passes the app's checks.
        o, used, raw = None, None, ""
        for variant in E.policy(to_ja):
            raw = run(E.build(variant, src, style, to_ja)[0]["content"])
            cand = E.clean(raw, src)
            if E.accept(cand, src, to_ja):
                o, used = cand, variant
                break
        # None = the app keeps the basic (ML Kit) translation for this message.
        o = o or ""
        rows.append({"id": it["id"], "prompt": used, "src": src, "ref": it["ref"], "out": o, "raw": raw,
                     "seconds": round(time.time() - t0, 1), "flags": E.checks(src, o, to_ja, style)})
        print("litertlm", it["id"], used or "REJECTED", o.replace("\n", " ")[:300] or "(basic translation kept)", rows[-1]["flags"], rows[-1]["seconds"], flush=True)
    rows_all[set_name] = rows
json.dump(rows_all, open(os.path.join(out, "litertlm_results.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
