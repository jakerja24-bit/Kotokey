"""
Convert SakanaAI/TinySwallow-1.5B-Instruct (Apache-2.0, Qwen2.5 architecture) into a
LiteRT-LM file for KotoKey's optional natural-translation model.

Versions are pinned to match the Android runtime the app uses (litertlm-android 0.11.0):
litert-torch 0.9.1 + litert-lm-builder 0.11.0. Run by .github/workflows/build-natural-model.yml.

Usage: python convert_tinyswallow.py <checkpoint_dir> <output_dir>
"""
import os, sys
from litert_torch.generative.examples.qwen import qwen
from litert_torch.generative.utilities import converter
from litert_torch.generative.utilities import export_config as export_config_lib
from litert_torch.generative.layers import kv_cache as kv_utils

ckpt, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
KV_CACHE = 2048
# Same export settings as Google's own published LiteRT-LM builds (gemma3, deepseek examples):
# transposed KV cache and the attention mask passed in by the runtime. With the default
# layout the runtime read the KV-head count (2) as the context length and refused any prompt.
model = qwen.build_1_5b_model(ckpt)
cfg = export_config_lib.ExportConfig()
cfg.kvcache_layout = kv_utils.KV_LAYOUT_TRANSPOSED
cfg.mask_as_input = True
converter.convert_to_litert(
    model,
    output_path=out,
    output_name_prefix="kotokey_tinyswallow_1.5b",
    # Our prompt is about 700 tokens; messages add up to a few hundred more.
    prefill_seq_len=[1024],
    kv_cache_max_len=KV_CACHE,
    export_config=cfg,
    quantize="dynamic_int8",
    output_format="litertlm",
    hf_tokenizer_model_path=os.path.join(ckpt, "tokenizer.json"),
    stop_tokens=["<|im_end|>", "<|endoftext|>"],
    user_prompt_prefix="<|im_start|>user\n",
    user_prompt_suffix="<|im_end|>\n",
    model_prompt_prefix="<|im_start|>assistant\n",
    model_prompt_suffix="<|im_end|>\n",
    llm_model_type="qwen2p5",
)
print("files:", os.listdir(out))
# v2: pinned torch 2.11 / torchao 0.17
# v3: tensorflow-cpu for the TFLite schema
# v4: transposed KV cache + mask as input (runtime saw a 2-token context before)
# v5: EGL for the 0.11 test runtime
# v6: eval script fixed for runtime 0.11
# v7: apt-get update before EGL
