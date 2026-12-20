#!/bin/sh
# POSIX shell repository validator for ai-engineering-playbook.
# Requires NO Python dependency — uses only standard POSIX tools.

set -eu

REPO_ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$REPO_ROOT"

FAILURES=0
CHECKS=0

ok() {
  CHECKS=$((CHECKS + 1))
  printf "PASS: %s\n" "$1"
}

fail() {
  CHECKS=$((CHECKS + 1))
  FAILURES=$((FAILURES + 1))
  printf "FAIL: %s\n" "$1" >&2
}

printf "=== Validating ai-engineering-playbook at %s ===\n" "$REPO_ROOT"

# 1. Required root files
for f in README.md AGENTS.md GEMINI.md CLAUDE.md CONTRIBUTING.md .gitignore .env.example; do
  if [ -s "$f" ]; then
    ok "root file exists and non-empty: $f"
  else
    fail "missing or empty root file: $f"
  fi
done

# 2. Required rule, agent, and template files
for f in \
  .agents/rules/engineering-principles.md \
  .agents/rules/security.md \
  .agents/rules/git-and-change-management.md \
  .agents/rules/documentation.md \
  .agents/workflows/README.md \
  .agents/mcp_config.json \
  agents/architect.md \
  agents/backend-engineer.md \
  agents/database-engineer.md \
  agents/qa-engineer.md \
  agents/security-engineer.md \
  agents/performance-engineer.md \
  agents/independent-reviewer.md \
  .github/pull_request_template.md \
  .github/workflows/validate.yml; do
  if [ -s "$f" ]; then
    ok "required file exists: $f"
  else
    fail "missing or empty required file: $f"
  fi
done

# 3. Rule file size cap (Antigravity 24,000 byte limit)
for f in AGENTS.md GEMINI.md CLAUDE.md .agents/rules/*.md; do
  [ -f "$f" ] || continue
  size=$(wc -c < "$f" | tr -d ' ')
  if [ "$size" -le 24000 ]; then
    ok "rule size within 24KB cap ($size bytes): $f"
  else
    fail "rule exceeds 24KB cap ($size bytes): $f"
  fi
done

# 4. Validate every SKILL.md has YAML frontmatter with matching name and non-empty description
EXPECTED_SKILLS="
architecture-review
java-spring-expert
database-review
debugging-investigator
performance-engineering
test-engineering
security-review
api-design
code-review
new-feature
bug-investigation
architecture-review-workflow
implement-from-spec
review-pull-request
release-readiness
learning-session
"

for skill in $EXPECTED_SKILLS; do
  sf=".agents/skills/$skill/SKILL.md"
  if [ ! -s "$sf" ]; then
    fail "missing or empty skill: $sf"
    continue
  fi
  first_line=$(sed -n '1p' "$sf")
  if [ "$first_line" != "---" ]; then
    fail "missing YAML frontmatter opening '---': $sf"
    continue
  fi
  fm_name=$(awk 'NR==1{next} /^---$/{exit} /^name:/{sub(/^name:[[:space:]]*/, ""); print; exit}' "$sf")
  fm_desc=$(awk 'NR==1{next} /^---$/{exit} /^description:/{found=1} found{print}' "$sf")
  if [ "$fm_name" != "$skill" ]; then
    fail "frontmatter name '$fm_name' does not match folder '$skill': $sf"
  elif [ -z "$fm_desc" ]; then
    fail "missing frontmatter description: $sf"
  else
    ok "skill frontmatter valid: $skill"
  fi
done

# 5. Validate .agents/mcp_config.json contains valid JSON if node is available
if command -v node >/dev/null 2>&1; then
  if node -e "JSON.parse(require('fs').readFileSync('.agents/mcp_config.json','utf8'))" >/dev/null 2>&1; then
    ok "valid JSON: .agents/mcp_config.json"
  else
    fail "invalid JSON: .agents/mcp_config.json"
  fi
else
  printf "SKIP: node not found; skipped JSON syntax parse of .agents/mcp_config.json\n"
fi

# 6. Check no forbidden files (.env, keys, spreadsheets) exist in repo tree
# Narrowly scoped allowlist: projects/etrading-exchange-simulator/docs/PRODUCT_BACKLOG.xlsx (GAP-05)
ALLOWLIST_XLSX="./projects/etrading-exchange-simulator/docs/PRODUCT_BACKLOG.xlsx"
forbidden=$(find . -not -path './.git/*' \
  \( -name '.env' -o -name '.env.local' -o -name '*.pem' -o -name '*.key' -o -name '*.xlsx' -o -name '*.xls' \) \
  ! -path "$ALLOWLIST_XLSX")
if [ -z "$forbidden" ]; then
  ok "no forbidden secret/data files present (PRODUCT_BACKLOG.xlsx allowlisted)"
else
  fail "forbidden files detected: $forbidden"
fi

# 6b. Regression check: verify global *.xlsx ignore rule still blocks other Excel files
if command -v git >/dev/null 2>&1 && [ -d .git ]; then
  if git check-ignore -q "other/private.xlsx" && ! git check-ignore -q "projects/etrading-exchange-simulator/docs/PRODUCT_BACKLOG.xlsx"; then
    ok "gitignore regression: blocks other *.xlsx while allowing PRODUCT_BACKLOG.xlsx"
  else
    fail "gitignore regression failed for *.xlsx rules"
  fi
fi

# 7. Lightweight secret-pattern scan (excludes validator itself)
secret_hits=$(grep -rnE '(AKIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{36}|sk-[A-Za-z0-9]{20,}|-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----)' . \
  --exclude-dir=.git --exclude='validate-repo.sh' || true)
if [ -z "$secret_hits" ]; then
  ok "no high-confidence secret patterns detected"
else
  fail "potential secret pattern detected (inspect manually)"
fi

# 8. Check relative Markdown links resolve to existing files/directories
BROKEN_LINKS=0
md_files=$(find . -not -path './.git/*' -not -path '*/node_modules/*' -not -path '*/target/*' -not -path '*/dist/*' -name '*.md' | sort)
for md in $md_files; do
  md_dir=$(dirname "$md")
  # Extract inline markdown links matching ](target)
  links=$(grep -oE '\]\([^)#[:space:]]+' "$md" | sed 's/^](//' || true)
  for target in $links; do
    case "$target" in
      http://*|https://*|mailto:*|file://*|urn:*|/*)
        continue
        ;;
      *)
        resolved="$md_dir/$target"
        if [ ! -e "$resolved" ]; then
          printf "FAIL: broken link in %s -> %s\n" "$md" "$target" >&2
          BROKEN_LINKS=$((BROKEN_LINKS + 1))
        fi
        ;;
    esac
  done
done

if [ "$BROKEN_LINKS" -eq 0 ]; then
  ok "all relative Markdown links resolve"
else
  fail "$BROKEN_LINKS broken relative Markdown link(s) found"
fi

printf "\n=== Validation Summary: %d checks run, %d failed ===\n" "$CHECKS" "$FAILURES"
if [ "$FAILURES" -ne 0 ]; then
  exit 1
fi
