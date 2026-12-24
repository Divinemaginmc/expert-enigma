# Feishu messages (capability pack example)

```
manifest.json         skills only, installs directly
manifest.full.json    adds the send tool (webhook); early shape, current validation rejects it (scripts must be .sh, permissions must be run-scripts - see the README one level up)
skills/feishu/SKILL.md
scripts/send.py       tool script: POST to a Feishu custom-bot webhook
build.py              builds the zip (Python standard library only)
```

## Build

```bash
python plugins/examples/com.example.feishu/build.py
# skills build only:
python plugins/examples/com.example.feishu/build.py --only skill
```

Zip entries always use `/` and contain only the manifest, `skills/` and (for the tool build) `scripts/`.

## Behaviour after install

### Skill

- The plugin skill name is `com.example.feishu/feishu`; `skill_read` accepts `plugin:com.example.feishu/feishu`.
- Disabling the plugin hides it from the next task's search; uninstalling deletes the skill.

### Tool (once converted to the current shape)

- The manifest's `send` becomes `plugin_com_example_feishu_send` (`plugin_<id with dots as underscores>_<tool name>`), with `external` risk going through the existing approval flow.
- The script runs in the app process via `/system/bin/sh <script> <args file>`; the argument JSON is in `$VEXIA_ZOVEX_ARGS_FILE` (also passed as the first argument) and the script's last line prints JSON; there is no python3 in the app process.
- There are no plugin settings and no plugin secret: the webhook/secret come from tool arguments; to keep them out of the conversation, put them on the Environment variables page like `vexia_zovex.translate` does and read them from environment variables.

## Verifying the tool script by hand

```bash
echo '{"webhook":"https://open.feishu.cn/open-apis/bot/v2/hook/xxx","text":"Test from Vexia Zovex"}' \
  | python plugins/examples/com.example.feishu/scripts/send.py
```

A real webhook really sends the message; check the target and content first. The script never prints the webhook/secret; on failure the last line is `{"ok": false, "error": ...}`.
