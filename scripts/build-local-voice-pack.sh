#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cache_dir="${NEXUS_VOICE_CACHE:-/tmp/nexus-assistant-voice-cache}"
work_dir="$(mktemp -d)"
pack_root="${work_dir}/russian-v1"
output_dir="${project_dir}/dist"
output_path="${output_dir}/nexus-russian-voice-v1.zip"

asr_name="sherpa-onnx-small-zipformer-ru-2024-09-18"
tts_name="sherpa-onnx-supertonic-3-tts-int8-2026-05-11"

cleanup() {
    rm -rf "${work_dir}"
}
trap cleanup EXIT

mkdir -p "${cache_dir}" "${pack_root}/asr" "${pack_root}/tts" "${pack_root}/licenses"

download() {
    local url="$1"
    local output="$2"
    local expected_sha="$3"

    if [[ -f "${output}" ]] &&
        printf '%s  %s\n' "${expected_sha}" "${output}" | sha256sum --check --status
    then
        return
    fi

    rm -f "${output}"
    curl --fail --location --retry 3 --output "${output}" "${url}"
    printf '%s  %s\n' "${expected_sha}" "${output}" | sha256sum --check
}

download \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/${asr_name}.tar.bz2" \
    "${cache_dir}/${asr_name}.tar.bz2" \
    "f766cea7df7e7204a5eac9edfba2d05e7546523a88e803f4a110b1865358d51a"
download \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/${tts_name}.tar.bz2" \
    "${cache_dir}/${tts_name}.tar.bz2" \
    "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427"
download \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx" \
    "${cache_dir}/silero_vad.onnx" \
    "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"
download \
    "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v1.13.4/LICENSE" \
    "${cache_dir}/sherpa-onnx-LICENSE" \
    "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"

tar --no-same-owner -xjf "${cache_dir}/${asr_name}.tar.bz2" -C "${work_dir}"
install -m 0644 "${work_dir}/${asr_name}/encoder.int8.onnx" "${pack_root}/asr/encoder.int8.onnx"
install -m 0644 "${work_dir}/${asr_name}/decoder.onnx" "${pack_root}/asr/decoder.onnx"
install -m 0644 "${work_dir}/${asr_name}/joiner.int8.onnx" "${pack_root}/asr/joiner.int8.onnx"
install -m 0644 "${work_dir}/${asr_name}/tokens.txt" "${pack_root}/asr/tokens.txt"
install -m 0644 "${cache_dir}/silero_vad.onnx" "${pack_root}/asr/silero_vad.onnx"

tar --no-same-owner -xjf "${cache_dir}/${tts_name}.tar.bz2" -C "${work_dir}"
for model_file in \
    duration_predictor.int8.onnx \
    text_encoder.int8.onnx \
    vector_estimator.int8.onnx \
    vocoder.int8.onnx \
    tts.json \
    unicode_indexer.bin \
    voice.bin
do
    install -m 0644 "${work_dir}/${tts_name}/${model_file}" "${pack_root}/tts/${model_file}"
done

install -m 0644 "${cache_dir}/sherpa-onnx-LICENSE" \
    "${pack_root}/licenses/sherpa-onnx-and-russian-asr-APACHE-2.0.txt"
install -m 0644 "${work_dir}/${tts_name}/LICENSE" \
    "${pack_root}/licenses/supertonic-MIT.txt"

printf 'nexus-russian-voice-v1\n' > "${pack_root}/PACK_VERSION"
TZ=UTC find "${pack_root}" -exec touch -d '@1704067200' {} +
mkdir -p "${output_dir}"
rm -f "${output_path}"
(
    cd "${work_dir}"
    TZ=UTC zip -X -9 "${output_path}" -@ <<'PACK_FILES'
russian-v1/
russian-v1/tts/
russian-v1/tts/tts.json
russian-v1/tts/text_encoder.int8.onnx
russian-v1/tts/vocoder.int8.onnx
russian-v1/tts/voice.bin
russian-v1/tts/vector_estimator.int8.onnx
russian-v1/tts/duration_predictor.int8.onnx
russian-v1/tts/unicode_indexer.bin
russian-v1/asr/
russian-v1/asr/silero_vad.onnx
russian-v1/asr/tokens.txt
russian-v1/asr/encoder.int8.onnx
russian-v1/asr/joiner.int8.onnx
russian-v1/asr/decoder.onnx
russian-v1/licenses/
russian-v1/licenses/sherpa-onnx-and-russian-asr-APACHE-2.0.txt
russian-v1/licenses/supertonic-MIT.txt
russian-v1/PACK_VERSION
PACK_FILES
)

sha256sum "${output_path}"
