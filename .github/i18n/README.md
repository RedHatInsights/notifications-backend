# i18n — Phrase TMS pipeline (integrations bundle pilot)

Wires this repository's Quarkus Qute message-bundle `.properties` files to the
Phrase TMS translation workflow through the central
[`RedHatInsights/i18n-hub`](https://github.com/RedHatInsights/i18n-hub) in hub
mode. Full design and rationale are tracked under Jira RHCLOUD-52563.

Design N (native `.properties` end to end, no ICU, shared `hcc-ui` Phrase
project). Pilot scope: the `integrations` bundle, French only.

## Files here

| File | Purpose |
|---|---|
| `phrase-tms-integrations.json` | Phrase TMS config for the `integrations` bundle. Uses the `hcc-ui` preset (shared project) with the `qute-properties` adapter and `fr` target. The preset pins `formatjs-json` on both source and target, so both `sourceCatalog.adapter` and `targetAdapter` are set explicitly to `qute-properties`. |
| `catalog-validation.json` | `validate-ci` config: parity check (keys + `{placeholders}`) between the source and `_fr` catalogs. |
| `../workflows/i18n-locale-validation.yml` | PR workflow calling the hub's reusable `i18n-validate.yml`. |

Runtime state written by the pipeline (do not hand-edit): batch records on the
`i18n-tms-state-integrations` branch; translations land as PRs editing
`common-template/src/main/resources/messages/integrations_fr.properties`.

## Remaining steps to go live (external — blocked on upstream)

1. **Tooling adapter merges.** The built-in `.properties` adapters in
   `RedHatInsights/i18n-tooling` (RHCLOUD-52563) — `java-properties` (ICU) and
   `qute-properties` (Qute, used here). Until merged, the adapter referenced by
   these configs does not exist.
2. **Hub `phraseFile` change merges.** `.properties` phraseFile allowed in
   `RedHatInsights/i18n-hub` (RHCLOUD-52563).
3. **Hub re-pins tooling** past `341ba9f` to a SHA that includes step 1, then
   update the `uses:` ref in `i18n-locale-validation.yml` to that same SHA.
4. **Register in the hub** — open a PR to `i18n-hub` `consumers.json`:

   ```json
   {
     "name": "notifications-backend-integrations",
     "repository": "RedHatInsights/notifications-backend",
     "baseRef": "master",
     "configPath": ".github/i18n/phrase-tms-integrations.json",
     "phraseFile": "notifications-backend.integrations.en.properties"
   }
   ```

   `phraseProject` is omitted — the shared `hcc-ui` project comes from the preset.
5. **Install the GitHub App.** Request that a `RedHatInsights` org owner add this
   repo to the `hcc-i18n-tms-sync` App installation (`contents: write`,
   `pull-requests: write`) in the registration PR.
6. **Branch ruleset.** If branch creation is restricted, exclude
   `i18n-tms-state-integrations` and `i18n/phrase-*` so the App can create state
   and locale PR branches.
7. **Phrase project.** Confirm the shared `hcc-ui` project has a `.properties`
   import setting and a `\{[^}]+\}` do-not-translate placeholder rule.

## Scaling

Add one config + one `consumers.json` entry + one `state.branch` per additional
bundle (`layout`, `rbac`, …), following the per-bundle pattern above.
