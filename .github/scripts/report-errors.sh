#!/usr/bin/env bash
# Re-publishes the important lines of failed Gradle runs as workflow annotations,
# which are readable without signing in (raw job logs are not).
# GitHub keeps at most 10 error annotations per step, so lines are packed into a few big ones.
set -u

emit() { # $1 = title, stdin = body
  local body
  body=$(cat)
  [ -z "$body" ] && return
  body=${body//'%'/'%25'}
  body=${body//$'\r'/}
  body=${body//$'\n'/'%0A'}
  echo "::error title=$1::$body"
}

for log in gradle-test.log gradle-assemble.log gradle-androidtest.log gradle-lint.log; do
  [ -f "$log" ] || continue
  # Compiler errors (Kotlin "e: ", javac/KSP/AAPT "error:"), Gradle's failure summary, failed tests.
  grep -nE '^e: |error:|ERROR:|FAILED|What went wrong|^> |Could not |Unresolved|Caused by|Exception' "$log" \
    | grep -vE '^\s*[0-9]+:\s+at ' \
    | head -120 | emit "$log: errors"
  # The block after "What went wrong" usually holds the real reason.
  awk '/What went wrong/{p=1} p{print; n++} n>=40{exit}' "$log" | emit "$log: what went wrong"
done

# Lint errors (text report): "path:line: Error: message [Id]" lines.
for txt in app/build/reports/lint-results-debug.txt app/build/intermediates/lint_intermediate_text_report/debug/*/lint-results-debug.txt; do
  [ -f "$txt" ] || continue
  grep -E ": Error: " "$txt" | head -60 | emit "lint errors"
  break
done

# Failed unit tests: test name + first lines of the failure message.
if compgen -G "app/build/test-results/**/*.xml" >/dev/null 2>&1 || ls app/build/test-results/*/*.xml >/dev/null 2>&1; then
  for xml in app/build/test-results/*/*.xml; do
    awk '/<testcase /{tc=$0} /<failure /{print tc; c=12} c-->0{print}' "$xml"
  done | head -150 | emit "failed tests"
fi
exit 0
