#!/usr/bin/env bash
#
# Source lines of code, production vs test, broken down by package.
#
# "Code" is a line that is not blank and not a comment. A comment is a line
# starting with //, or any line of a /* ... */ block (Javadoc included); a line
# that opens a block after some code counts as code, the block's later lines as
# comment. It is an
# approximation, not a parser: a comment marker inside a string or a text block
# is taken at face value. Good enough for proportions and trends, not for an
# exact figure.
#
# Usage:
#   scripts/sloc.sh            # run from anywhere; it finds the repo root itself
#
# Needs only bash, find and the system awk. Nothing to install.

set -euo pipefail

cd "$(dirname "$0")/.."

BASE="dev/ted/jittertravel"

# 12345 -> "12,345". By hand rather than printf's %'d, which the macOS awk
# does not support. Shared by both awk programs below that print counts.
COMMAS='function commas(n,  s) {
  s = sprintf("%d", n)
  while (s ~ /[0-9][0-9][0-9][0-9]/) sub(/[0-9][0-9][0-9]($|,)/, ",&", s)
  return s
}'

# One line per Java file: tier <TAB> package <TAB> code comment blank
per_file() {
  find src/main/java src/test/java -type f -name '*.java' -print0 |
    xargs -0 awk -v base="$BASE" '
      function flush() {
        if (file == "") return
        printf "%s\t%s\t%d %d %d\n", tier, pkg, code, cmt, blank
      }
      FNR == 1 {
        flush()
        file = FILENAME; code = cmt = blank = 0; inblock = 0
        tier = (file ~ /^src\/main\//) ? "main" : "test"
        pkg = file
        sub("^src/(main|test)/java/" base "/?", "", pkg)
        if (pkg ~ /\//) { sub(/\/[^\/]*$/, "", pkg); gsub(/\//, ".", pkg) } else pkg = "(root)"
      }
      {
        line = $0; sub(/^[ \t]+/, "", line)
        if (inblock) {
          if (line ~ /\*\//) {
            inblock = 0; rest = line; sub(/.*\*\//, "", rest)
            if (rest ~ /[^ \t]/) code++; else cmt++
          } else cmt++
          next
        }
        if (line == "") { blank++; next }
        if (line ~ /^\/\//) { cmt++; next }
        if (line ~ /^\/\*/) { if (line !~ /\*\//) inblock = 1; cmt++; next }
        code++
        # A block comment opened after code ("int x; /* start") still counts this
        # line as code, but the lines after it are comment until the */.
        # Strings go first, or every "/admin/**" matcher opens a comment.
        s = line
        gsub(/"([^"\\]|\\.)*"/, "", s)
        gsub(/\/\*([^*]|\*+[^*\/])*\*+\//, "", s)
        sub(/\/\/.*/, "", s)
        if (s ~ /\/\*/) inblock = 1
      }
      END { flush() }'
}

# awk cannot sort portably, so the table is three steps: aggregate, sort, print.
per_file | awk -F'\t' '
  {
    split($3, n, " ")
    files[$1, $2]++; code[$1, $2] += n[1]; cmt[$1, $2] += n[2]; pkgs[$2] = 1
  }
  END {
    for (p in pkgs)
      printf "%s\t%d\t%d\t%d\t%d\t%d\t%d\n", p,
        files["main", p], code["main", p], cmt["main", p],
        files["test", p], code["test", p], cmt["test", p]
  }' | sort | awk -F'\t' "$COMMAS"'
  function ratio(t, m) { return m ? sprintf("%.1f", t / m) : "-" }
  BEGIN {
    fmt = "%-16s %6s %8s %8s   %6s %8s %8s   %6s\n"
    printf "Java source lines by package (dev.ted.jittertravel.*)\n"
    printf "code = non-blank, non-comment lines; comment = // and /* ... */ lines (Javadoc included)\n\n"
    printf fmt, "", "main", "", "", "test", "", "", "test:"
    printf fmt, "package", "files", "code", "comment", "files", "code", "comment", "main"
    printf fmt, "-------", "-----", "----", "-------", "-----", "----", "-------", "-----"
  }
  {
    printf fmt, $1, commas($2), commas($3), commas($4), commas($5), commas($6), commas($7), ratio($6, $3)
    mf += $2; mc += $3; mm += $4; tf += $5; tc += $6; tm += $7
  }
  END {
    printf fmt, "-------", "-----", "----", "-------", "-----", "----", "-------", "-----"
    printf fmt, "TOTAL", commas(mf), commas(mc), commas(mm), commas(tf), commas(tc), commas(tm), ratio(tc, mc)
    printf "\nNon-comment Java lines, main + test: %s + %s = %s\n", commas(mc), commas(tc), commas(mc + tc)
    printf "Test code is %.0f%% of all Java code.\n", (mc + tc) ? 100 * tc / (mc + tc) : 0
  }'

# Non-Java resources: templates, CSS, SQL, properties. Non-blank lines only,
# since each of these has its own comment syntax.
printf '\nResources (non-blank lines of html/css/js/sql/properties/yml/xml)\n'
for dir in src/main/resources src/test/resources; do
  [ -d "$dir" ] || continue
  lines=$(find "$dir" -type f \( -name '*.html' -o -name '*.css' -o -name '*.js' -o -name '*.sql' \
            -o -name '*.properties' -o -name '*.yml' -o -name '*.yaml' -o -name '*.xml' \) -print0 |
          xargs -0 cat 2>/dev/null | grep -cv '^[[:space:]]*$' || true)
  printf '  %-20s %8s\n' "$dir" "$(awk -v n="$lines" "$COMMAS"' BEGIN { print commas(n) }')"
done
