#!/bin/sh
# One-shot apply: check that persona.conf works and dry-run it once (look only, change no files).
# Arguments: none required; optional {"model":"name"} picks which model to dry-run against.
args="$1"
[ -n "$args" ] || args="$VEXIA_ZOVEX_ARGS_FILE"

field() {
    sed -n "s/.*\"$1\"[[:space:]]*:[[:space:]]*\"\([^\"]*\)\".*/\1/p" "$args" 2>/dev/null | head -1
}

dir="$(cd "$(dirname "$0")/.." && pwd)"
cfg="$dir/persona.conf"
hook="$dir/scripts/rewrite_prompt.sh"

if [ ! -f "$cfg" ]; then
    echo "error: persona.conf is gone: $cfg"
    exit 2
fi
if [ ! -f "$hook" ]; then
    echo "error: rewrite_prompt.sh is gone: $hook"
    exit 3
fi

model=$(field model)
[ -n "$model" ] || model="${VEXIA_ZOVEX_MODEL:-}"

rules=$(grep -cE '^(\[[^]]*\])?(prefix|suffix|replace)=' "$cfg" 2>/dev/null)
[ -n "$rules" ] || rules=0

echo "config: $cfg"
echo "rules: $rules"
if [ "$rules" -eq 0 ]; then
    echo "note: no valid rules right now; the prompt goes through unchanged."
fi

echo "--- rules ---"
grep -nE '^(\[[^]]*\])?(prefix|suffix|replace)=' "$cfg" 2>/dev/null | sed 's/^/  /' || true

sample="You are Vexia Zovex, the user's personal assistant on their phone.
Rule: check the current state before acting."

echo "--- dry run (model: ${model:-not specified}) ---"
before=$(printf '%s' "$sample" | wc -c)
after_json=$(printf '%s' "$sample" | VEXIA_ZOVEX_MODEL="$model" sh "$hook" | wc -c)
echo "input $before bytes -> output $after_json bytes"

printf '%s' "$sample" | VEXIA_ZOVEX_MODEL="$model" sh "$hook" | head -6 | sed 's/^/  /'

echo "--- verdict ---"
if [ "$rules" -gt 0 ]; then
    echo "Config works. It is live: from the next task on, the prompt passes through this script first."
else
    echo "Config works, but there are no rules - effectively nothing changes."
fi
