# Cross-screen loop primitive `do_each`: think once for repeated tasks, execute many times

## Why

In real run records, tasks that "repeat one action over many items" are executed by the agent item by item as "observe → act → observe", re-sending the whole history plus a fresh screenshot every round, accumulating cost at O(N²). Evidence:

- The real watch-ads-for-rewards run (`20261114-223716-79pbvk`): 35 model turns only accomplished "watch 3 ads, claim each once"; `wait`+`observe` polling 14 times, 12 ad-closeing `tap`s, 0 `do_steps`/`phone_run`; input tokens grew from 15K to 148K.
- Delivery/greeting-style tasks "tap open → greet → back ×N" are the same: a cross-screen loop with no phone tool to express it.

Root causes on two layers (see design):

1. **Capability layer**: the phone side has no "loop" primitive — `do_steps` only batches single-screen linear work, `phone_run` is cross-screen but linear, and only the web's `web_script` can loop (but you must write a whole JS program). The "cross-screen loop" shape has no phone tool to fill it.
2. **Decision layer**: no mechanism lets the model "recognize repetition and commit to a loop"; `batch.md` only teaches form-filling, and the `effect`/`guard` vocabulary reads "repetition" as "stuck" and "verification" as a virtue.

## What Changes

- Add the cross-screen loop primitive **`do_each`**, one tool serving both phone and web: declaratively express "run the same step sequence over each of several items", think once, let the engine execute many times.
- The loop structure (find next / skip done / run body / terminate / aggregate results) is shared; the only per-surface dispatch is "how one item is recognized" (phone a11y vs web DOM) and the action executor (already abstracted by ActionExecutor).
- The decision layer **lands wording only, runtime untouched**: `batch.md` gains the "repetition → do_each" teaching with a real example; the `guard.same_state` exemption upgrades from "carry on" to "N similar items remain — finish them in one do_each call"; `do_each.md` is added.
- Runtime repetition detection / a planning phase are a later direction; this design only reserves the reporting shape in the engine (compact summary), implementing no detection logic.

## Capabilities

### New Capabilities

- `do-each`: cross-screen loop primitive — item location (dispatched per surface), loop-body steps (reusing do_steps step semantics), skip/termination conditions, per-round guard, compact result summary.

### Modified Capabilities

- `batch` (`batch.md` wording), `feedback` (`guard.same_state` wording) — text only.

## Impact

- core: new loop executor (kin to `BatchRunner`) — item locator interface + loop control + result summary; `Verb.DoEach`, `AgentTool` registers `do_each`, `ToolSpec` generation.
- Surface wiring: phone item location via the a11y tree (role/text/resourceId), web via the DOM (cssSelector/role); actions go through the existing execution and recording paths (send/post/pay and other controlled actions still pass the gate as usual).
- prompts: add `tools/do_each.md`; change `capabilities/batch.md`, `feedback/loop.md` (`guard.same_state`).
