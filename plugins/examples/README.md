# Plugin examples

Both examples use Feishu and show the two shapes the plugin system supports:

| Directory | Shape | What it can do today | Depends on |
|---|---|---|---|
| [`com.example.feishu/`](com.example.feishu/) | capability pack | `manifest.json` is a pure skill plugin and installs directly; `manifest.full.json` adds a webhook tool but is the old shape and no longer installs (see below) | skills; tools |
| [`com.example.feishu-connector/`](com.example.feishu-connector/) | connector (external) | just a manifest shape sample showing install instructions/command/status fields; runs no in-app code and the app no longer accepts `kind: "connector"` | — |

## Relationship to the official Feishu connector

The official Feishu connector runs on a computer (`vexia_zovex-feishu` / `/api/v1`) and turns Feishu direct messages into Vexia Zovex tasks, then sends results back to Feishu. By spec it is `kind: "connector"` and **never moves code into the app**.

`com.example.feishu/` takes the other path: a capability pack installed inside the app, providing Feishu operation skills and optionally sending messages directly through a custom-bot webhook. The two can coexist:

- direct messages come in through the computer-side connector;
- proactive one-offs like scheduled reminders and group notices use the capability pack's webhook tool;
- reading and replying to messages still go through the Feishu app or connector on the phone.

## Installing the skill build

1. Build the zip:

   ```bash
   python plugins/examples/com.example.feishu/build.py
   ```

   The artifact lands at `plugins/examples/com.example.feishu/dist/com.example.feishu-skill-0.1.0.zip`.

2. In the app open Settings › Advanced › Plugins › Install plugin and pick that zip.
3. Once enabled, the next task's `skill_search` finds `com.example.feishu/feishu`, `skill_read` can read it, and the body carries a "third-party plugin skill" marker.

## Tool build

The app already supports plugins with tools (the official [`vexia_zovex.translate`](../vexia_zovex.translate/) plugin is an installable tool plugin - copy its shape). The `com.example.feishu-full-0.2.0.zip` that `build.py` also produces is still the early shape and current validation rejects it: tool scripts must be `.sh` (`script_not_sh`, the example uses `send.py`) and permissions only accept `run-scripts` and `rewrite-prompt` (`invalid_permission`, the example says `sandbox.run` and `network`). To make it installable, follow `vexia_zovex.translate`: swap the script for a `.sh` and the permissions for `run-scripts`.

## Connector sample

The `installDocs`/`command`/`statusApi` fields in `com.example.feishu-connector/manifest.json` come from a planned shape. The official Feishu connector is already in the repo ([`companions/vexia_zovex-feishu`](../../companions/vexia_zovex-feishu/), usage in [`docs/feishu.md`](../../docs/feishu.md)); it goes through the computer-side `/api/v1` and never installs as a plugin. The validator only accepts `kind: "capability"`, so this sample cannot be installed - it is shape reference only.

## Safety rules

- Neither skills nor tools may change app-wide settings, models/keys, personal skills or other plugins' data.
- webhooks and secrets must not end up in logs or the conversation; the example tools read them from arguments.
- The examples only call Feishu's official custom-bot domain; the scripts do not retry and do not follow arbitrary redirects.
