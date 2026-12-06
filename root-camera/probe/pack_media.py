"""Pack a local picture or short clip for the K50 CameraService probe."""

from argparse import ArgumentParser
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--image", action="store_true", help="Use only the first decoded frame.")
    parser.add_argument("--width", type=int, default=640)
    parser.add_argument("--height", type=int, default=360)
    parser.add_argument("--fps", type=int, default=12)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()

    if not (2 <= args.width <= 1920 and 2 <= args.height <= 1920 and 1 <= args.fps <= 60):
        parser.error("Use dimensions within 2–1920 pixels and a rate within 1–60 FPS.")
    if args.input.resolve() == args.output.resolve():
        parser.error("Use a separate path for the frame bundle.")

    header = struct.Struct("<4sIIIIQ")
    frame_size = args.width * args.height * 4
    max_frames = (128 * 1024 * 1024 - header.size) // frame_size
    frame_limit = 1 if args.image else max_frames + 1
    resize = (
        f"scale={args.width}:{args.height}:force_original_aspect_ratio=decrease,"
        f"pad={args.width}:{args.height}:(ow-iw)/2:(oh-ih)/2:black"
    )
    if not args.image:
        resize = f"fps={args.fps},{resize}"

    with tempfile.TemporaryFile() as raw:
        subprocess.run([
            args.ffmpeg, "-v", "error", "-nostdin", "-i", str(args.input.resolve()),
            "-map", "0:v:0", "-an", "-vf", resize, "-frames:v", str(frame_limit),
            "-pix_fmt", "rgba", "-f", "rawvideo", "-",
        ], stdout=raw, check=True)
        count, remainder = divmod(raw.seek(0, 2), frame_size)
        if count == 0 or remainder:
            raise SystemExit("The selected file produced no complete video frames.")
        if count > max_frames:
            raise SystemExit("Frame bundle exceeds 128 MiB. Reduce output dimensions or FPS.")
        raw.seek(0)
        bundle = tempfile.NamedTemporaryFile(dir=args.output.parent, delete=False)
        temporary = Path(bundle.name)
        try:
            with bundle:
                bundle.write(header.pack(b"GVCF", 1, args.width, args.height, count,
                                         1_000_000_000 // args.fps))
                shutil.copyfileobj(raw, bundle)
            os.replace(temporary, args.output)
        finally:
            temporary.unlink(missing_ok=True)
    print(f"Packed {count} frame(s) at {args.width}×{args.height}.")


if __name__ == "__main__":
    main()
