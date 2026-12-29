#!/bin/sh
# Fetch the 3 bundled Real-ESRGAN ONNX models + license for QingSR (小晴超分).
# Usage: ./fetch_models.sh [dest_dir]
#        default dest: ./app/src/main/assets/models (relative to this script)
# Every file is verified against a pinned SHA-256 before it is moved into place.
# Already-present files with a matching hash are skipped (no network needed).
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
DEST="${1:-$SCRIPT_DIR/app/src/main/assets/models}"
mkdir -p "$DEST"

sha256_of() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print $1}'
    else
        shasum -a 256 "$1" | awk '{print $1}'
    fi
}

# fetch <filename> <url> <expected_sha256>
fetch() {
    file="$1"; url="$2"; expected="$3"
    target="$DEST/$file"
    if [ -f "$target" ] && [ "$(sha256_of "$target")" = "$expected" ]; then
        echo "OK (cached) $file"
        return
    fi
    echo "Downloading $file"
    echo "  from $url"
    curl -fL --retry 3 --connect-timeout 20 -o "$target.part" "$url"
    actual="$(sha256_of "$target.part")"
    if [ "$actual" != "$expected" ]; then
        echo "SHA-256 mismatch for $file" >&2
        echo "  expected $expected" >&2
        echo "  actual   $actual" >&2
        rm -f "$target.part"
        exit 1
    fi
    mv "$target.part" "$target"
    echo "OK $file  sha256=$actual"
}

# --- Super-resolution (Real-ESRGAN official weights, ONNX opset 17, dynamic H/W) ---
# Converted by skillsafe-ai on Hugging Face from the official xinntao/Real-ESRGAN
# .pth releases; URLs below are pinned to the exact repo revisions verified.
# Original weights:
#   realesr-general-x4v3.pth        v0.2.5.0  sha256 8dc7edb9ac80ccdc30c3a5dca6616509367f05fbc184ad95b731f05bece96292
#   RealESRGAN_x4plus.pth           v0.1.0    sha256 4fa0d38905f75ac06eb49a7951b426670021be3018265fd191d2125df9d682f1
#   RealESRGAN_x4plus_anime_6B.pth  v0.2.2.4  sha256 f872d837d3c90ed2e05227bed711af5671a6fd1c9f7d7e91c911a61f155e99da
fetch real_esrgan_general_x4v3.onnx \
    "https://huggingface.co/skillsafe-ai/realesr-general-x4v3/resolve/042a40bc4c918349ad3e2e607a68ae509a4c27b5/model.onnx" \
    a946f7a9397021b9b6b7e71df3d2821b04cc09ff244423b7ca79cb191ce4a00e
fetch real_esrgan_x4plus.onnx \
    "https://huggingface.co/skillsafe-ai/realesrgan-x4plus/resolve/107475e49b7d46412cc966481efccc3500955801/model.onnx" \
    4851ec156207d271f5328605d0582eeb851e656227da8aca093ced9e60789291
fetch realesrgan_x4plus_anime_6b.onnx \
    "https://huggingface.co/skillsafe-ai/realesrgan-x4plus-anime-6b/resolve/c001be50fae1c7a2bae8b2b4dec5e6fcbdbcca96/model.onnx" \
    9a029dae374b2cd4c3eb2dbbed857e22e6d785687c767aa12828e7356b9fb378

# --- License (upstream text, verbatim) ---
fetch LICENSE_RealESRGAN.txt \
    "https://raw.githubusercontent.com/xinntao/Real-ESRGAN/master/LICENSE" \
    4a699ec4863d96a91fc265948a0c90033f7e8735d515524dcf3444736406e0c2

echo "All models fetched and verified into $DEST"
