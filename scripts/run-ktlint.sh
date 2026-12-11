#!/usr/bin/env bash
# Run the pinned ktlint, cached under ~/.cache/ynfo-ktlint.
# Download is atomic (unique temp + rename) so parallel hooks stay safe.
set -euo pipefail

KTLINT_VERSION=2.0.0
CACHE_DIR="${KTLINT_CACHE_DIR:-${HOME}/.cache/ynfo-ktlint}"
BIN="${CACHE_DIR}/ktlint-${KTLINT_VERSION}"

if [[ ! -x "${BIN}" ]]; then
  mkdir -p "${CACHE_DIR}"
  PART="${BIN}.part.$$"
  curl -sSfL -o "${PART}" \
    "https://github.com/ktlint/ktlint/releases/download/${KTLINT_VERSION}/ktlint"
  chmod +x "${PART}"
  mv -f "${PART}" "${BIN}"
fi

exec "${BIN}" --reporter=plain "$@"
