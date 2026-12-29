"""GigaAM Multilingual v2 RNN-T. Use the pinned local loader and both tokenizers."""
import hashlib
from pathlib import Path

from . import model_cache
from .settings import FS

REVISION = "c9d7aee4afe99fcc50064ac3ebab35d7db6fbc36"
FILES = {
    "model.safetensors": "1ea6b24faa308791b02e6916450a63b2a2ff401a7d890e08deaf34fc2acfe869",
    "modeling_gigaam.py": "8d3f50834b60fe515d02232345314df083f9527910fb6e45fb5c4bd0f089c7a1",
    "config.json": "a5d0b02874ba2956558a43a230b74faa71ae4dc491c26b68caf4f6c3cc862dda",
    "e2e_tokenizer.model": "3b049685e51a893350452f31613b47f4bd7640857f53facdf32266de82df3c0a",
    "raw_tokenizer.model": "c51fe228b747218891e3facdaeda12957065f4238452c377f38f76d3c2d4c423",
    "vad.safetensors": "fd8dfeba717992416d7f76689977c4ae9e9cc99737c1853ed625355b9f2bf692",
    "vad_config.json": "a2668614c2e0f8385115b6676c10c4cc02eb105bec4b4982582c56838c4b1141",
}


def resolve(status):
    from huggingface_hub import snapshot_download

    def fetch(**kwargs):
        kwargs["revision"] = REVISION
        return snapshot_download("ai-sage/GigaAM-Multilingual-v2", allow_patterns=list(FILES), **kwargs)

    path = Path(model_cache._resolve(fetch, tuple(FILES), status, "multilingual-v2"))
    # trust_remote_code below only runs the audited revision. Check the
    # actual files even if they came from an existing shared HF cache.
    for name, expected in FILES.items():
        with (path / name).open("rb") as f:
            digest = hashlib.sha256()
            for chunk in iter(lambda: f.read(1024 * 1024), b""):
                digest.update(chunk)
        if digest.hexdigest() != expected:
            raise ValueError("GigaAM Multilingual checksum mismatch: " + name)
    return str(path)


def load(path, device):
    from transformers import AutoModel
    return AutoModel.from_pretrained(path, local_files_only=True, trust_remote_code=True,
                                     device=device, fp16_encoder=device == "cuda").eval()


def recognize(model, audio, language):
    import torch

    if len(audio) < FS // 10:
        return ""
    with torch.inference_mode():
        net = model.model
        samples = torch.as_tensor(audio, device=net._device, dtype=torch.float32)
        if samples.numel() > FS * 24:
            # Avoid quadratic full-context allocations for a long recording.
            stream = model.create_stream(future_context_ms=640, language=language)
            text = [stream.transcribe_partial(packet)["e2e"].text for packet in samples.split(FS * 2)]
            text.append(stream.flush()["e2e"].text)
            return "".join(text).strip()
        length = torch.tensor([samples.numel()], device=net._device)
        encoded, lengths = net(samples.unsqueeze(0), length, language=language)
        return net.decode(encoded, lengths)["e2e"][0].strip()
