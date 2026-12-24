---
name: passive-recon
display: Public-information recon
description: Investigate using only public data sources: official sites, public announcements, certificate transparency logs, encyclopedias, news, public databases. Never send a probing request to the target host; every lead must keep a clickable source link.
---

# Public-information recon

This is a **look-only** investigation workflow: no scanning, no brute forcing, no login attempts, no crafted attack requests. It does exactly one thing - turn information scattered across public places into a ledger someone else can re-check.

## When to enter

- The user asks you to look up a company, product, person or domain, and the information may be scattered across several public sources.
- The user asks "does this claim have a source" or "help me verify this".
- You have already searched three or four rounds in one investigation and are starting to lose track of which lead came from where.

## Steps

1. **Fix the question first**: write "what needs to be established" as three to five answerable questions. Say up front what cannot be established; do not change the goal while searching.
2. **Public sources only**, in priority order: official sites and announcements -> government/regulator disclosures -> certificate transparency logs (crt.sh) -> mainstream news -> encyclopedias and public databases -> community discussion (leads only, never conclusions).
3. **Book every lead on the spot**: record it with `ledger`, `source` link mandatory. Anything without a link, however plausible, does not go in.
4. **Cross-check**: every fact needs at least two sources that did not **both copy the same press release**; with only one source, mark it "single source".
5. **Close out**: group the ledger by question and label each "verified / single source / doubtful / not found" - the not-founds are written down too.
6. **Deliver**: ledger path + conclusions + the source behind each conclusion.

## Where it goes wrong

- **Treating a search summary as the original text**: summaries drop qualifiers. Open the original before booking it.
- **Forgetting this is "no packets"**: once you start port scanning, trying logins or running directory wordlists, you have crossed the line. None of that happens here.
- **A source that is a reprint**: three sites re-running one article is still one source.
- **Writing "not found" as "does not exist"**: the first is an investigation result, the second is a conclusion; they are far apart.
- **Writing the ledger as an essay**: one line per entry - fact + source - is enough.

## What counts as done

- Every ledger entry has a clickable source; `ledger` accepts no entry without one.
- Conclusions are sorted into the four buckets "verified / single source / doubtful / not found", with no inference mixed into verified.
- The user can re-check everything themselves by following the ledger.
- No probing request was ever sent to the target host.

## When to stop and hand back to the user

- The subject involves personal privacy (address, phone number, ID card, family) - do public identity and public roles only, and stop there.
- What the user wants is "can we get in" / "are there vulnerabilities" - that is a second-tier capability requiring written authorization; say plainly it cannot be done.
- Sources contradict each other and none can be falsified.
- Continuing needs a paid database or internal material.
