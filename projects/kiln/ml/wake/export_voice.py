"""Exports a Piper training checkpoint as a generator for piper-sample-generator (decision #88).

piper-sample-generator ships one voice (LibriTTS-R, mostly American speakers), exported from Piper's
checkpoint the same way: the Lightning checkpoint's VitsModel, its `model_g` saved with torch.save,
next to the voice's config as <name>.pt.json. More voices (VCTK: 109 speakers, many accents, CC BY
4.0) give "hey Ori" more accents to learn.

    python export_voice.py <checkpoint.ckpt> <config.json> <out.pt>
Runs where piper-sample-generator is importable (PYTHONPATH=/data/piper-sample-generator).
"""
import json
import shutil
import sys

import torch


def main(ckpt_path: str, config_path: str, out_path: str) -> None:
    from piper_train.vits.lightning import VitsModel

    ckpt = torch.load(ckpt_path, map_location="cpu", weights_only=False)
    hp = dict(ckpt.get("hyper_parameters", {}))
    state = ckpt["state_dict"]
    print("hyper_parameters:", sorted(hp))
    print("state_dict:", len(state), "tensors; prefixes:", sorted({k.split(".")[0] for k in state}))

    model = VitsModel(**hp)
    gen = {k[len("model_g."):]: v for k, v in state.items() if k.startswith("model_g.")}
    missing, unexpected = model.model_g.load_state_dict(gen, strict=False)
    print("generator: missing", len(missing), missing[:8], "unexpected", len(unexpected), unexpected[:8])
    if missing:
        sys.exit("the checkpoint's generator doesn't match piper-sample-generator's VITS")

    g = model.model_g.eval()
    g.dec.remove_weight_norm()
    torch.save(g, out_path)
    config = json.load(open(config_path))
    json.dump(config, open(out_path + ".json", "w"), indent=2)
    print("wrote", out_path, "with", config.get("num_speakers"), "speakers")


if __name__ == "__main__":
    main(*sys.argv[1:4])
