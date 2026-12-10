#!/usr/bin/env bash
# Checks the agent-doc conventions in AGENTS.md ("Working in this repo") under a root directory:
#   - CLAUDE.md has the same content as AGENTS.md;
#   - AGENTS.md, and every plan, research and workflow doc, has a .compressed.md sibling;
#   - every .compressed.md names its source in its first line, and that source exists.
# It cannot tell whether a compressed doc still says what its source says.
#
# Usage: check_agent_docs.sh ROOT
set -euo pipefail

root="${1:?usage: check_agent_docs.sh ROOT}"
failures=0

fail() {
  echo "FAIL: $1" >&2
  failures=$((failures + 1))
}

check_doc() {
  local doc="$1" source expected actual
  case "$doc" in
    *.compressed.md)
      source="${doc%.compressed.md}.md"
      [ -f "$source" ] || fail "$doc has no source $source"
      expected="<!--COMPRESSED v1; source:$(basename "$source")-->"
      actual="$(head -n 1 "$doc")"
      [ "$actual" = "$expected" ] || fail "$doc: first line is '$actual', expected '$expected'"
      ;;
    *)
      [ -f "${doc%.md}.compressed.md" ] || fail "$doc has no ${doc%.md}.compressed.md"
      ;;
  esac
}

if [ ! -f "$root/AGENTS.md" ]; then
  fail "$root/AGENTS.md is missing"
else
  cmp -s "$root/AGENTS.md" "$root/CLAUDE.md" || fail "CLAUDE.md is missing or differs from AGENTS.md"
  check_doc "$root/AGENTS.md"
fi
if [ -f "$root/AGENTS.compressed.md" ]; then
  check_doc "$root/AGENTS.compressed.md"
fi

for kind in plans research workflows; do
  dir="$root/thoughts/shared/$kind"
  [ -d "$dir" ] || continue
  # -L: under Bazel every runfile is a symlink.
  while IFS= read -r doc; do
    check_doc "$doc"
  done < <(find -L "$dir" -type f -name '*.md')
done

if [ "$failures" -ne 0 ]; then
  echo "$failures problem(s) found." >&2
  exit 1
fi
echo "Agent docs OK."
