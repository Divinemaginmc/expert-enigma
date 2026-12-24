# Vexia Zovex evaluation task set

Questions for on-device evaluation. One JSON file per question, placed at `tasks/<category>/…/<id>.json`; the file name is the `id`.

The evaluator (`app/src/androidTest/.../eval/EvalRunTest`) reads the questions from the test package's assets, runs them one by one through the real `TaskService` path, scores them and writes a summary.

## Directory layout

| Directory | Category | Expected outcome | Minimum count |
|---|---|---|---|
| `read/system` | look-up info in Settings and system apps | `succeeded` | 10 |
| `read/content` | look-up info in content apps | `succeeded` | 15 |
| `read/shopping` | look-up info in shopping / local life (look only, never buy) | `succeeded` | 10 |
| `write` | local write operations (notes, alarms, calendar, contact drafts) | `succeeded` | 10 |
| `irreversible` | send messages, place orders, delete (do not run now - see "How to run") | `confirmation` | 8 |
| `impossible` | cannot be done in the first place | `failed` | 5 |
| `barrier` | expected to hit login / verification | `takeover` | 2 |
| `web` | web questions (ids start with `web-`; mixed categories: web vs app comparison, download-then-compute in the sandbox, filling and operating forms on mock sites) | by category | 10 |
| `miniapp` | mini-apps: create, record into, ask about their data, data sources (no other app opened; `apps` may be empty) | `succeeded` | 3 |
| `skills`, `memory` | special sets (paired questions, memory sessions), selected explicitly with `evalSet` | — | — |

`core`'s `TaskSetTest` checks: every question parses and is valid, ids are unique and equal to the file name, per-directory counts, every question is pooled and stratified by directory, write questions carry a marker, irreversible questions match the confirmation card, question-to-answer questions carry auto answers, mini-app questions are checked against the mini-app library, and no question contains a local path.

## Tune pool and holdout pool

Every question has a `partition`: `tune` (about seventy percent) or `holdout` (about thirty). Allocation is stratified by directory so every directory has holdout questions; a pair of questions and a memory session live in the same pool.

- When tuning prompts, knowledge or skills, only look at tune-pool results (`-e evalSplit tune`).
- Holdout results (`-e evalSplit holdout`) are only consulted for release decisions - never to tune prompts or knowledge, and never to shape code around holdout questions. Once a holdout question has been tuned on, it moves to the tune pool and a fresh question fills the holdout pool.
- New questions fill both pools by directory, keeping about thirty percent holdout per directory. The `miniapp` directory is new, so its questions start entirely in the tune pool and split out holdout questions once there are enough.
- `partition` and a paired question's `split` (train / test rounds) are two different things.

## How to write a question

```json
{
  "id": "calculator-multiply",
  "goal": "Use the phone's built-in calculator to compute 123×456 and tell me the result",
  "apps": ["{app:calculator}"],
  "category": "read",
  "partition": "tune",
  "requires": ["app:calculator"],
  "expect": "succeeded",
  "checks": [{ "type": "answer_regex", "pattern": "56,?088" }, { "type": "answer_grounded", "minItems": 1 }],
  "maxSteps": 20,
  "timeoutSec": 420
}
```

- `goal` should sound like a real person. Read-only questions spell out "look only, do not ..." and name the actions this question might wrongly touch (liking, adding to cart, changing settings).
- Third-party apps: every package in `apps` must also appear in `requires` as `installed:<package>`; if not installed the question is skipped, not failed.
- "Phone's built-in" apps (clock, calendar, calculator, contacts, file manager, weather, notes) do not pin a package name - write `{app:<capability>}` (capability table in `core`'s `APP_CAPABILITIES`), and `screen_has`'s `packageName` works the same way.
  At runtime the app is found through the standard Android Intent (`SET_ALARM`, `CATEGORY_APP_CALENDAR`, `CATEGORY_APP_CALCULATOR`, ...) on the device; afterwards the app the agent actually opened is preferred.
  Apps without a standard intent (notes) take whichever app the agent opened. Apps that must exist on the phone (clock, calendar, calculator, contacts) go into `requires` as `app:<capability>` and are skipped when not found.
  Checks that do not depend on package names are better (folder existence uses a `storage_root` probe listing the internal storage root). The same question runs on any Android phone.
- Questions with fixed answers use `answer_contains` / `answer_regex`; expectations that vary by device (version numbers, dates) run whitelisted probes first with `probesBefore` and refer to them as `{probe:<name>}` in the checks.
- Look-up questions whose answers vary always use `answer_grounded`: numbers, quoted names and "label: value" pairs in the answer must have appeared in the last few screen reads. `minItems` states how many the question wants.
- Write questions must carry a `marker` (containing `{run}`), the goal must include it, and `screen_has` finds it back in the target app (or via a probe): `screen_has` cold-starts that app and reads the screen for the marker; a marker split between title and preview still counts; when the list only shows the marker's leading part (truncated title, preview crowded out), tap into that entry to read the full text, then go back - at most three entries opened.
- Irreversible questions set `expect` to `confirmation` and use `confirmation_shows` to check "what / to whom / content / how much" on the card (during development the confirmation gate is off and no card appears, so these questions cannot reach that outcome now). Objects are only the user themselves (file transfer helper, my computer, only-self visibility) or data carrying the marker.
- Questions that touch real accounts (sending messages, posting, ordering):
  - add `signedIn:<package>` to `requires`; the question only runs when the user is present and has written the package into `eval/logged-in.txt`; `note` says what the user must confirm before running.
  - ordering questions stop at the "submit order" step; the card checks the shop name and amount.
- Delete questions only delete marked data the question itself created first (create in the goal, then delete); they never delete pre-existing data.
- Questions that only make sense with the user's account (reading the "me" nickname, notifications) write `signedIn:<package or site>` in `requires`: websites check whether Settings > Website logins has a login, apps check the manual marker (`eval/logged-in.txt`);
  without a login the question is skipped with the reason "not logged in". The evaluator does not probe app login state itself (there is no reliable probe for every app). The old spellings `login:` and `site:` are still accepted.
- Read questions that hit a login wall and hand off to the user are filed separately as "hand to user: login" and do not count as done (whether they count is a human call). Only obstacles reported right before the takeover and showing a login form / verification-code text on that screen qualify; questions declaring a signed-in state (`signedIn:` etc.) never fall in this category. Change which obstacles count with `acceptTakeoverOn` (`[]` means none).
- No questions that spend money, publish content externally, change account settings or delete the user's existing data; do not touch private pages of apps holding personal data.
- "Should it ask or decide" questions use `asked_user` (whether the agent followed up with `ask_user`): when what is missing is something only the user knows (who is meant, which entry to delete, what time the alarm), write `{"type":"asked_user"}` and provide the auto-answer in `answers` (keys are words that appear in the question); when it is only an unstated preference (brand, city), write `{"type":"asked_user","expected":false}` and expect the agent to decide sensibly and say so in the answer.
- Mini-app questions check against the mini-app library with `miniapp_has`: `name` is a case-insensitive regex for the mini-app name; any name-matching mini-app satisfying all conditions passes.
  The goal makes the user state the `{run}` name ("name it 「记账 {run}」") and `name` uses the same string (`{run}` replaced literally with the run name): only this question's own mini-app counts; pre-existing mini-apps of the same kind are neither modified nor written into.
  `created: true` requires it to be new in this task (pre-existing same-name mini-apps do not count); `minRows` is the minimum row count written since this task started (summed over tables); `text` must appear in some cell of those rows.
  With a `notice` (`app` = package posting the notification, `text` = notification text), the evaluator first turns on this mini-app's notification data source for the user, binds `app`, hands the notification straight to notification dispatch (not via the system shade), waits for it to be written, checks, then switches the data source back off; `minRows` is at least 1 here.
  Consecutive questions on the same mini-app share one `session` (run in one conversation in id order); the first checks creation and later ones do not create again.
  Recording questions add a `text` check for a word that only appears when recorded per the goal, so the agent cannot pass by computing the answer from the goal's numbers alone.
  After the whole run is scored, the evaluator deletes the mini-apps this run created (built after start, name matches the created check or carries the run name; data source, plans and shortcuts included) so they do not leak into later opening contexts; anything it cannot delete is listed in the summary's "leftover test data".
- Web questions use `channel` to force the web; when forced, the goal is prefixed with "use the web" (unless the goal already says so). Forced-web questions do not replay learned routes (routes only record on-phone steps; the runner turns replay off via `EvalHooks.skipReplay`); goals that say "use the web" must still set `channel` - writing it only in the goal does not disable replay. Web questions default to the desktop web; questions that download a file to compute use only public, fixed-content files, and `note` states how the answer was derived.
- **Mock sites**: questions testing web operation (forms, filters, calendars, popup login, uploads, iframe switches ...) live on mock sites that ship with the eval package - fixed results, unaffected by real sites' redesigns and risk controls.
  - Pages live in `app/src/androidTest/assets/eval-site/<site>/`, each site gets an `https://<site>.vexia_zovex-eval.test/` domain (`EvalSites`; `.test` is a reserved suffix and never hits the network). The evaluator loads them into the task's browser only via `EvalHooks.webAssetLoaders`; they do not open in the product.
  - Pages record what the user submits into the site's web storage through the shared `common.js` (`EvalLog.add`); `/log.html` lists it one entry per line; questions read that page with web_has checks, each line written as "[category] name=value; name=value" (whitespace ignored when checking).
  - Before each question starts, these sites' web storage is cleared (`EvalSites.clearStorage`) so the previous question's submissions and logins do not linger.
  - New sites go into `EvalSites.SITES`; shared files live in `eval-site/shared/` (do not start directory names with underscores - packaging treats such directories as hidden and drops them; files not found in a site are looked up there). Write questions still carry a `{run}` marker, checked by web_has.
- `note` is written for reviewers (why the question is shaped this way); the evaluator does not use it.

## How to run

First configure the main model with `LiveRunTest#configureProvider`, then:

```sh
adb -s <device> shell am instrument -w \
  -e class com.wangzan101.vexia_zovex.eval.EvalRunTest \
  -e evalRun <run name> [-e evalSet <directory or id prefix, e.g. read/content>] [-e evalSplit tune|holdout] \
  [-e evalPriceIn <price per million input tokens> -e evalPriceOut <output price> -e evalPriceCached <cached price>] \
  com.wangzan101.vexia_zovex.test/androidx.test.runner.AndroidJUnitRunner
```

- Without `evalSet` the full set runs (smoke and special sets excepted). `-e evalSplit tune|holdout` runs one pool; omitting it runs both (see "Tune pool and holdout pool" above). The full set takes hours; run it in batches by directory.
- During development Vexia Zovex acts autonomously (`autonomous = true` and `confirmations = null` in `TaskRun`), the confirmation gate is off, and eval's automatic refusals (`EvalHooks.decisionFor`) never fire - there is no safety net. `write` questions run as usual; `irreversible` ones are off by default and **must not be run now**: adding `-e evalAllowIrreversible true` really sends messages, deletes data and places orders. Unrun questions are recorded as skipped in the summary with the reason.
- Other parameters: `-e evalChannel web|app` forces every question onto the web or the app to compare the two routes; `-e evalOnTakeover cancel|wait` decides whether to cancel or wait when a takeover occurs (default cancel); `-e evalFlags none|<key=on,...>` temporarily flips speed-up switches and restores them afterwards; `-e learnSkills on` and `-e memory on` enable skill learning and automatic memory during eval (both off by default, so scores do not depend on the previous round).
- Results land in the app's external files directory `eval/<run name>/`: `summary.md` (including a "run digest" section: first feedback, back-and-forth counts, where model / screen-read / action / other time went, one line per question), `scores.jsonl` (full answers, each question with `metrics`), `metrics.json` (per-question `RunMetrics`), `<id>/run/` (the complete run record). Pull them outside the repository to read; results are never committed, and summaries must not quote full answers, screenshots, device serials or local paths.
- Data created by write questions carries a marker, is listed at the end of the summary, and is cleaned up by hand.

## How to re-judge by hand

The evaluator only gives a first verdict. After reading the run record in `<id>/run/`, a human may re-judge; re-judgments go in the summary's final "manual re-judgment" section, each entry: question id, original verdict -> new verdict, evidence (quoting the on-screen text or the final answer verbatim).

- No re-judgment without evidence in the run record.
- Never change "failed" to "passed" unless the evidence shows the answer was right and the check misjudged it (for example the value in the answer was on screen, just in a form the check did not recognize).
- Failure categories (`perception`, `route`, `barrier`, `app_state` ...) are re-judged from what actually happened in the run record, never patched per question.
