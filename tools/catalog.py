#!/usr/bin/env python3
"""Builds app/src/main/assets/models.json from the list below, with real sizes and hashes from Hugging Face.

Scores run from 0 to 100 on one scale shared by every model. They are an editorial reading of the
benchmarks published in each model card, good for ranking models that fit a phone and for nothing else.
`lookup` marks models whose inactive weights are a table that can stay on disk.
"""
import json, pathlib, sys, urllib.request
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/models.json"
USES = ["chat", "prose", "code", "math", "agents", "languages", "vision"]
MINISTRAL = ["en", "fr", "es", "de", "it", "pt", "nl", "zh", "ja", "ko", "ar"]
LFM = ["en", "ar", "zh", "fr", "de", "ja", "ko", "es", "pt", "it", "vi", "th", "id", "hi", "ru", "pl"]

def m(id, name, maker, total, active, thinking, scores, standard, free, langs=None, license="Apache 2.0"):
    return dict(id=id, name=name, maker=maker, total=total, active=active, thinking=thinking, languages=langs or [],
                license=license, lookup=id.startswith("gemma-4-e"), scores=dict(zip(USES, scores)), standard=standard, abliterated=free)

def qwen(size, s, quants, free_quants):
    return m(f"qwen3.5-{size.lower()}", f"Qwen3.5 {size}", "Alibaba", float(size[:-1]), float(size[:-1]), "toggle", s,
             (f"unsloth/Qwen3.5-{size}-GGUF", [f"Qwen3.5-{size}-{q}.gguf" for q in quants], "mmproj-F16.gguf"),
             (f"mradermacher/Huihui-Qwen3.5-{size}-abliterated-GGUF", [f"Huihui-Qwen3.5-{size}-abliterated.{q}.gguf" for q in free_quants],
              f"Huihui-Qwen3.5-{size}-abliterated.mmproj-Q8_0.gguf"))

MODELS = [  #                     chat prose code math agents lang vision
    qwen("0.8B", [38, 30, 28, 34, 30, 42, 45], ["Q8_0", "Q4_0"], ["Q8_0", "Q4_K_M"]),
    qwen("2B",   [54, 46, 44, 55, 48, 58, 62], ["Q4_0", "Q8_0"], ["Q4_K_M", "Q8_0"]),
    qwen("4B",   [68, 58, 64, 76, 74, 72, 80], ["Q4_0", "Q4_K_M"], ["Q4_K_M"]),
    qwen("9B",   [78, 68, 74, 84, 80, 79, 86], ["Q4_0", "Q4_K_M"], ["Q4_K_M"]),
    m("gemma-4-e2b", "Gemma 4 E2B", "Google", 5.1, 2.3, "toggle", [64, 66, 48, 56, 55, 74, 60],
      ("unsloth/gemma-4-E2B-it-GGUF", ["gemma-4-E2B-it-Q4_0.gguf", "gemma-4-E2B-it-Q4_K_M.gguf"], "mmproj-F16.gguf"),
      ("llmfan46/gemma-4-E2B-it-ultra-uncensored-heretic-GGUF", ["gemma-4-E2B-it-ultra-uncensored-heretic-Q4_K_M.gguf"], "gemma-4-E2B-it-mmproj-BF16.gguf")),
    m("gemma-4-e4b", "Gemma 4 E4B", "Google", 8.0, 4.5, "toggle", [74, 76, 60, 68, 66, 82, 70],
      ("unsloth/gemma-4-E4B-it-GGUF", ["gemma-4-E4B-it-Q4_0.gguf", "gemma-4-E4B-it-Q4_K_M.gguf"], "mmproj-F16.gguf"),
      ("llmfan46/gemma-4-E4B-it-ultra-uncensored-heretic-GGUF", ["gemma-4-E4B-it-ultra-uncensored-heretic-Q4_K_M.gguf"], "gemma-4-E4B-it-mmproj-BF16.gguf")),
    m("gemma-4-26b-a4b", "Gemma 4 26B A4B", "Google", 25.2, 3.8, "toggle", [88, 86, 82, 88, 84, 90, 84],
      ("unsloth/gemma-4-26B-A4B-it-GGUF", ["gemma-4-26B-A4B-it-UD-IQ4_XS.gguf"], "mmproj-F16.gguf"),
      ("mradermacher/gemma-4-26B-A4B-it-heretic-GGUF", ["gemma-4-26B-A4B-it-heretic.IQ4_XS.gguf"], None)),
    m("ministral-3-3b", "Ministral 3 3B", "Mistral", 3.4, 3.4, "none", [58, 56, 50, 52, 54, 66, 56],
      ("unsloth/Ministral-3-3B-Instruct-2512-GGUF", ["Ministral-3-3B-Instruct-2512-Q4_0.gguf", "Ministral-3-3B-Instruct-2512-Q4_K_M.gguf"], "mmproj-F16.gguf"),
      ("Abiray/Huihui-Ministral-3B-Instruct-2512-abliterated-GGUF", ["Huihui-Ministral-3B-Abliterated-Q4_K_M.gguf"], None), MINISTRAL),
    m("ministral-3-8b", "Ministral 3 8B", "Mistral", 8.5, 8.5, "none", [72, 72, 64, 64, 68, 78, 68],
      ("unsloth/Ministral-3-8B-Instruct-2512-GGUF", ["Ministral-3-8B-Instruct-2512-Q4_0.gguf", "Ministral-3-8B-Instruct-2512-Q4_K_M.gguf"], "mmproj-F16.gguf"),
      ("mradermacher/Ministral-3-8B-Instruct-2512-BF16-abliterated-GGUF", ["Ministral-3-8B-Instruct-2512-BF16-abliterated.Q4_K_M.gguf"],
       "Ministral-3-8B-Instruct-2512-BF16-abliterated.mmproj-Q8_0.gguf"), MINISTRAL),
    m("lfm2.5-24b-a2b", "LFM2.5 24B A2B", "Liquid AI", 24, 2.0, "always", [80, 66, 78, 84, 88, 72, 0],
      ("unsloth/LFM2.5-24B-A2B-GGUF", ["LFM2.5-24B-A2B-UD-Q4_K_XL.gguf"], None),
      ("AtomicChat/LFM2.5-24B-A2B-Uncensored-GGUF", ["LFM2.5-24B-A2B-Uncensored-AD-Q4_K_M.gguf"], None), LFM, "LFM 1.0"),
]

def build(spec):
    repo, files, eyes = spec
    data = json.load(urllib.request.urlopen(urllib.request.Request(
        f"https://huggingface.co/api/models/{repo}?blobs=true", headers={"User-Agent": "noskel-catalog"}), timeout=30))
    assert not data.get("gated"), repo
    blobs = {s["rfilename"]: dict(file=s["rfilename"], bytes=s["size"], sha256=s["lfs"]["sha256"]) for s in data["siblings"] if s.get("lfs")}
    return dict(repo=repo, files=[blobs[f] for f in files], mmproj=blobs[eyes] if eyes else None)

for model in MODELS:
    for kind in ("standard", "abliterated"):
        model[kind] = build(model[kind])
    print(model["name"], *(f'{f["file"]} {f["bytes"] / 1e9:.2f} GB' for k in ("standard", "abliterated") for f in model[k]["files"]), sep="\n   ", file=sys.stderr)
OUT.write_text(json.dumps(dict(version=1, models=MODELS), indent=1) + "\n")
