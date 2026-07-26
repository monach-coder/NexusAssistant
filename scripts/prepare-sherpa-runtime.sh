#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cache_dir="${NEXUS_VOICE_CACHE:-/tmp/nexus-assistant-voice-cache}"
libs_dir="${project_dir}/app/libs"
sherpa_version="1.13.4"
aar_path="${cache_dir}/sherpa-onnx-${sherpa_version}.aar"
expected_sha="03f9c4df965f21c71269365a7951a7f23b5696fddd093fa318c80d65550ab780"

mkdir -p "${cache_dir}" "${libs_dir}"

if [[ ! -f "${aar_path}" ]] ||
    ! printf '%s  %s\n' "${expected_sha}" "${aar_path}" | sha256sum --check --status
then
    rm -f "${aar_path}"
    curl --fail --location --retry 3 \
        --output "${aar_path}" \
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${sherpa_version}/sherpa-onnx-${sherpa_version}.aar"
    printf '%s  %s\n' "${expected_sha}" "${aar_path}" | sha256sum --check
fi

install -m 0644 "${aar_path}" "${libs_dir}/sherpa-onnx-${sherpa_version}.aar"
printf 'Pinned sherpa-onnx runtime is ready.\n'
