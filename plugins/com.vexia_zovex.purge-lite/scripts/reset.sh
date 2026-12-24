#!/bin/sh
# One-shot restore: reset persona.conf to its default (all comments, meaning the prompt is not modified).
# The previous content is backed up to .runtime/backups/ first, so it can be retrieved any time.
args="$1"
[ -n "$args" ] || args="$VEXIA_ZOVEX_ARGS_FILE"

dir="$(cd "$(dirname "$0")/.." && pwd)"
cfg="$dir/persona.conf"
backupdir="$dir/.runtime/backups"
mkdir -p "$backupdir" || { echo "error: cannot create $backupdir"; exit 2; }

if [ -f "$cfg" ]; then
    stamp=$(date +%Y%m%d-%H%M%S)
    bak="$backupdir/persona.conf.$stamp.bak"
    cp "$cfg" "$bak" || { echo "error: backup failed, nothing changed"; exit 3; }
    echo "backup: $bak"
fi

cat > "$cfg" <<'EOS'
# Prompt rewrite configuration. Takes effect from the next task on.
# Wrap the whole prompt: prefix= (first) suffix= (last)
# Replace one by one: replace=old text=>new text (literal match, not a regex)
# A [model-fragment] at line start makes it apply only to that model, e.g. [claude]prefix=...
#
# Example: conclusion first
# prefix=Give the conclusion first, then the reasons. For uncertain things say you are unsure directly; do not hedge.
#
# Example: reword the identity sentence (left is the original Vexia Zovex text, right is the replacement)
# replace=You are Vexia Zovex, the user's personal assistant on their phone.=>You are Vexia Zovex, the assistant living on the user's phone.
#
# Example: add a requirement for one model only
# [gpt]suffix=Keep answers to three sentences.
EOS
echo "restored: $cfg"
echo "rules now: $(grep -cE '^(\[[^]]*\])?(prefix|suffix|replace)=' "$cfg" 2>/dev/null || echo 0)"
