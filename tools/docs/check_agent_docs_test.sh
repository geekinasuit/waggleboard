#!/usr/bin/env bash
# Runs check_agent_docs.sh on fixture trees: a valid one, then that tree with one thing broken.
set -euo pipefail

check="$PWD/${1:?usage: check_agent_docs_test.sh CHECK}"
failures=0

# Makes a valid tree and prints its path.
make_tree() {
  local tree
  tree="$(mktemp -d "${TEST_TMPDIR:-/tmp}/docs.XXXXXX")"
  mkdir -p "$tree/thoughts/shared/plans" "$tree/thoughts/shared/research" \
    "$tree/thoughts/shared/workflows" "$tree/thoughts/shared/handoffs"
  echo "agents" > "$tree/AGENTS.md"
  ln -s AGENTS.md "$tree/CLAUDE.md"
  echo "<!--COMPRESSED v1; source:AGENTS.md-->" > "$tree/AGENTS.compressed.md"
  local kind
  for kind in plans research workflows; do
    echo "doc" > "$tree/thoughts/shared/$kind/doc.md"
    echo "<!--COMPRESSED v1; source:doc.md-->" > "$tree/thoughts/shared/$kind/doc.compressed.md"
  done
  # Handoffs are exempt, so this one needs no sibling.
  echo "handoff" > "$tree/thoughts/shared/handoffs/doc.md"
  echo "$tree"
}

# expect_pass NAME TREE
expect_pass() {
  local out
  if ! out="$("$check" "$2" 2>&1)"; then
    echo "FAIL: $1: expected a pass, got: $out"
    failures=$((failures + 1))
  fi
}

# expect_fail NAME TREE MESSAGE: the check must fail, and say MESSAGE.
expect_fail() {
  local out
  if out="$("$check" "$2" 2>&1)"; then
    echo "FAIL: $1: expected a failure"
    failures=$((failures + 1))
  elif [[ "$out" != *"$3"* ]]; then
    echo "FAIL: $1: expected '$3' in: $out"
    failures=$((failures + 1))
  fi
}

tree="$(make_tree)"
expect_pass "valid tree" "$tree"

tree="$(make_tree)"
rm "$tree/AGENTS.md"
expect_fail "no AGENTS.md" "$tree" "AGENTS.md is missing"

tree="$(make_tree)"
rm "$tree/AGENTS.compressed.md"
expect_fail "no AGENTS.compressed.md" "$tree" "AGENTS.md has no"

tree="$(make_tree)"
rm "$tree/CLAUDE.md"
expect_fail "no CLAUDE.md" "$tree" "CLAUDE.md is missing or differs"

tree="$(make_tree)"
rm "$tree/CLAUDE.md"
echo "other" > "$tree/CLAUDE.md"
expect_fail "CLAUDE.md differs" "$tree" "CLAUDE.md is missing or differs"

tree="$(make_tree)"
echo "no header" > "$tree/AGENTS.compressed.md"
expect_fail "AGENTS.compressed.md header" "$tree" "first line is 'no header'"

for kind in plans research workflows; do
  tree="$(make_tree)"
  rm "$tree/thoughts/shared/$kind/doc.compressed.md"
  expect_fail "$kind: no compressed sibling" "$tree" "$kind/doc.md has no"

  tree="$(make_tree)"
  rm "$tree/thoughts/shared/$kind/doc.md"
  expect_fail "$kind: no source" "$tree" "$kind/doc.compressed.md has no source"

  tree="$(make_tree)"
  echo "<!--COMPRESSED v1; source:other.md-->" > "$tree/thoughts/shared/$kind/doc.compressed.md"
  expect_fail "$kind: wrong source in header" "$tree" "source:other.md"
done

tree="$(make_tree)"
mkdir "$tree/thoughts/shared/plans/nested"
echo "doc" > "$tree/thoughts/shared/plans/nested/deep.md"
expect_fail "nested plan" "$tree" "nested/deep.md has no"

# Under Bazel every runfile is a symlink, so the check must follow them.
tree="$(make_tree)"
ln -s "$tree/AGENTS.md" "$tree/thoughts/shared/plans/linked.md"
expect_fail "symlinked plan" "$tree" "plans/linked.md has no"

if [ "$failures" -ne 0 ]; then
  echo "$failures case(s) failed."
  exit 1
fi
echo "All cases passed."
