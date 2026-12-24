---
name: purge-method
display: Prompt rewrite method
description: The process for reviewing and changing a system prompt or host config someone else wrote: review first, back up, change one spot only, verify after, keep a rollback. Applies to any local prompt file.
---

# Prompt rewrite method

Changing a prompt is not writing a prompt. When writing you only think about the effect; when changing, the first job is **not to break what is still in use**. This workflow comes from host-patching tools, with the attack part removed and only the engineering part kept.

## When to enter

- The user says "look at this prompt", "help me adjust its settings", "why does it always answer like that".
- The user mentions a directory, a `.md`/`.json` config, or some app's prompt file.
- Before you yourself touch any file outside the plugin directory.

## Steps

1. **Review**: scan the directory with `scan` to get candidate files and hit counts; then `read_part` to read only the first few dozen lines.
   Decide first whether this is a "system prompt", "user data" or "program code" - the three are changed in completely different ways.
2. **State what will change**: one sentence of "it is like this now -> change it to this -> because ...".
   What cannot be changed (it is inside an APK, on a read-only partition) is said on the spot; do not force a try.
3. **Back up**: `backup` first copies the original into the plugin's own backup directory; note the returned path.
   Never proceed to step 4 without a backup.
4. **Change one spot only**: touch one paragraph at a time with `patch` doing a **literal** replacement (not a regex), and always fill `expect`:
   you expect exactly 1 occurrence here. `patch` backs up by itself; when the match count differs from `expect` it writes not one character - that is on purpose.
5. **Verify**: say "how we will know the change is right". Run it when it can run; when it cannot, at least give a before/after comparison: what was read before, what is read after.
6. **Keep the rollback**: tell the user the backup path. To revert, use `restore` (it keeps a copy of the current content too, so the rollback itself can be undone).

## Where it goes wrong

- **Treating "not found" as "does not exist"**: the scan has suffix and keyword limits; not scanned does not mean not there.
- **Changing too much at once**: when three changes break something, you do not know which one did it.
- **Starting without a backup**: the only irreversible mistake; everything else can be redone. `patch` backs up automatically, but do not bypass it with hand-written sed.
- **Writing `find` as a regex**: `patch` is a literal match; `.*` will look for those two literal characters, not a wildcard.
- **Leaving `expect` empty**: a word appears 20 times in the file and you only want to change 1; empty means all of them change.
- **Treating program code as a prompt**: strings in code are often compiled into the artifact - editing the source has no effect.
- **Overreaching scope**: the user asked about one file; do not go change a whole directory.

## What counts as done

- You stated which file and which passage changed, and what it said before and after.
- The backup path is written down; the user can restore from it.
- The change was verified: the matches count printed by `patch` matched expectations, and it was read back with `read_part`.
- The user has the backup path and knows how to use `restore`.
- No file was touched that the user did not ask you to touch.

## When to stop and hand back to the user

- The file is outside readable reach (inside an APK, on a read-only partition, needs root).
- The spot to change has several readings and picking wrong is costly.
- What the user wants is an effect like "make it not get restricted", which is beyond what editing one text file can do - say so directly, do not dance around it.
- The file to touch is the user's own data (chat history, photos, accounts), not configuration.
