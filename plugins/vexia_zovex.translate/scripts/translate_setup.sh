#!/system/bin/sh
# doc - for the plugin's skills: print a document from the plugin directory (the app has nothing to read with but cat, so everything goes through here).
# cat was the original idea; this placeholder stays so future documents can be fetched by section - today only whole files are supported.
set -u
ARGS="${1:-${VEXIA_ZOVEX_ARGS_FILE:-}}"
NAME=$(sed -n 's/.*"name"[[:space:]]*:[[:space:]]*"\([a-z_]*\)".*/\1/p' "$ARGS" 2>/dev/null | head -n 1)
[ -n "$NAME" ] || NAME="translate-setup"
DIR="$(dirname "$0")/../docs"
FILE="$DIR/$NAME.md"
if [ ! -f "$FILE" ]; then
  printf '{"ok":false,"error":"not_found","message":"no such document: %s (available: translate-setup)"}\n' "$NAME"
  exit 0
fi
printf '{"ok":true,"name":"%s","text":"' "$NAME"
sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' "$FILE" | sed -e ':a' -e 'N' -e '$!ba' -e 's/\n/\\n/g' -e 's/\r//g' -e 's/\t/\\t/g'
printf '"}\n'
