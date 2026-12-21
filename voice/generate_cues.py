"""Generate the bundled voice cues with Supertonic 3 (voice F1), on this machine only.

Usage: uv run --no-project --with supertonic python voice/generate_cues.py <out-dir>
Each line of voice/cues.txt becomes <out-dir>/<key>.m4a, where key is the first
16 hex characters of SHA-256 over the UTF-8 text. The apps compute the same key
and fall back to the platform TTS when a file is missing.
"""
import hashlib, pathlib, subprocess, sys, tempfile
from supertonic import TTS

def key(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]

def main() -> None:
    out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
    lines = [l for l in (pathlib.Path(__file__).parent / "cues.txt").read_text(encoding="utf-8").splitlines() if l]
    tts = TTS(auto_download=True)
    style = tts.get_voice_style(voice_name="F1")
    with tempfile.TemporaryDirectory() as tmp:
        for text in lines:
            wav, _ = tts.synthesize(text, voice_style=style, lang="ko")
            w = pathlib.Path(tmp) / "cue.wav"
            tts.save_audio(wav, str(w))
            subprocess.run(["afconvert", "-f", "m4af", "-d", "aac", "-b", "48000", str(w), str(out / f"{key(text)}.m4a")], check=True)
    print(f"{len(lines)} cues -> {out}")

if __name__ == "__main__":
    main()
