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
    return text_of(conv.send_message(prompt, max_output_tokens=300))


rows_all = {}
for set_name in ["dev_en_ja", "heldout_en_ja", "dev_ja_en", "heldout_ja_en"]:
    items = json.load(open(os.path.join(E.HERE, set_name + ".json"), encoding="utf-8"))["items"]
    to_ja = set_name.endswith("en_ja")
    rows = []
    for it in items:
        src = it["en"] if to_ja else it["ja"]
        style = it.get("style", "masculine")
        t0 = time.time()
        raw = run(E.en_ja_prompt(src, style) if to_ja else E.ja_en_prompt(src))
        o = E.clean(raw)
        rows.append({"id": it["id"], "src": src, "ref": it["ref"], "out": o, "raw": raw,
                     "seconds": round(time.time() - t0, 1), "flags": E.checks(src, o, to_ja, style)})
        print("litertlm", it["id"], o.replace("\n", " ")[:300], rows[-1]["flags"], rows[-1]["seconds"], flush=True)
    rows_all[set_name] = rows
json.dump(rows_all, open(os.path.join(out, "litertlm_results.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
